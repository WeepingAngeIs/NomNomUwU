"""Hosted one-shot verification on a disposable checkout. Never persist readable inputs or results."""
from pathlib import Path
from cryptography.hazmat.primitives.asymmetric.x25519 import X25519PrivateKey, X25519PublicKey
from cryptography.hazmat.primitives import serialization, hashes
from cryptography.hazmat.primitives.kdf.hkdf import HKDF
from cryptography.hazmat.primitives.ciphers.aead import AESGCM
import sys, json, io, os, hashlib, zipfile, time, subprocess, re, base64, gzip, urllib.request, urllib.error

def sha(b): return hashlib.sha256(b).hexdigest()
def rawkey(key): return key.public_bytes(serialization.Encoding.Raw,serialization.PublicFormat.Raw)
def require(condition,label):
    if not condition: raise RuntimeError(label)

if __name__=='__main__':
    work=Path(os.environ['RUNNER_TEMP'])/'nom-review'
    work.mkdir(exist_ok=True,mode=0o700)
    run=os.environ['GITHUB_RUN_ID']
    commit=os.environ['GITHUB_SHA']
    recipient=bytes.fromhex(os.environ['REVIEW_KEY'])
    patch_hash=os.environ['PATCH_SHA']
    aad=(run+'|'+commit+'|'+patch_hash).encode()
    def derive(private, peer, label):
        return HKDF(algorithm=hashes.SHA256(),length=32,salt=hashlib.sha256(aad).digest(),info=label).derive(private.exchange(X25519PublicKey.from_public_bytes(peer)))
    require(os.environ.get('GITHUB_REPOSITORY')=='WeepingAngeIs/NomNomUwU' and
            os.environ.get('GITHUB_REF_NAME')=='codex/nomnomuwu-neoforge-1.21.1' and
            os.environ.get('RUNNER_ENVIRONMENT')=='github-hosted','approved disposable runner required')
    if sys.argv[1]=='init':
        key=X25519PrivateKey.generate()
        (work/'private').write_bytes(key.private_bytes(serialization.Encoding.Raw,serialization.PrivateFormat.Raw,serialization.NoEncryption()))
        (work/'receiver.json').write_text(json.dumps(dict(run=run,commit=commit,patch_sha256=patch_hash,public_key=rawkey(key.public_key()).hex())))
    elif sys.argv[1]=='receive':
        # Accept exactly one fixed digest on this run, encrypted by the reviewer's ephemeral key.
        private=X25519PrivateKey.from_private_bytes((work/'private').read_bytes())
        secret=derive(private,recipient,b'input')
        (work/'private').unlink()
        (work/'reply').write_bytes(derive(private,recipient,b'output'))
        endpoint='https://api.github.com/repos/WeepingAngeIs/NomNomUwU/contents/ci-inputs/'+run+'.sealed?ref=codex%2Fnomnomuwu-neoforge-1.21.1'
        for attempt in range(75):
            request=urllib.request.Request(endpoint, headers={'Accept':'application/vnd.github.raw+json','Authorization':'Bearer '+os.environ['GITHUB_TOKEN'],'Cache-Control':'no-cache'})
            try:
                with urllib.request.urlopen(request, timeout=12) as response: packet=base64.b64decode(response.read(512000))
                break
            except urllib.error.HTTPError as exc:
                if exc.code not in (404,502,503): raise
            time.sleep(8)
        else: raise RuntimeError('No matching sealed input was received')
        authenticated=AESGCM(secret).decrypt(packet[:12],packet[12:],aad)
        patch=gzip.decompress(authenticated[32:])
        # Reuse the audited archive from the original hosted build. Never forward credentials on redirect.
        old='48843674661|91fea394210180c16c8a98ed172ff19c1bab5005|0eef85a41e29b68dc0d99842b9d19407b25cacf6b661d42cb2275f5b6d57ddb2'
        uri='https://api.github.com/repos/WeepingAngeIs/NomNomUwU/actions/artifacts/16555780317/zip'
        request=urllib.request.Request(uri,headers={'Accept':'application/vnd.github+json'})
        request.add_unredirected_header('Authorization','Bearer '+os.environ['GITHUB_TOKEN'])
        for attempt in range(3):
            try:
                with urllib.request.urlopen(request,timeout=30) as response: old_zip=response.read(500000)
                break
            except (OSError,urllib.error.URLError):
                if attempt==2: raise RuntimeError('Could not retrieve prior sealed archive') from None
                time.sleep(5)
        require(sha(old_zip)=='5e696e54f4e82d76d5ccc64d812a2505324c20afa8f7c03a9c6eead9227b31e6','prior Actions artifact identity')
        buf=zipfile.ZipFile(io.BytesIO(old_zip)).read('receipt.bin')
        proof=zipfile.ZipFile(io.BytesIO(AESGCM(authenticated[:32]).decrypt(buf[:12],buf[12:],old.encode())))
        record=proof.read('results/provenance.json')
        meta=json.loads(record)
        name=meta['file']
        require(re.fullmatch(r'NomNomUwU-[a-zA-Z0-9.-]+[.]jar',name) is not None and '..' not in name,'unexpected candidate name')
        jar=proof.read(name)
        require(meta['sha256']==sha(jar) and meta['bytes']==len(jar) and meta['run_id']==old.split('|')[0]
                and meta['commit']==old.split('|')[1] and json.loads(proof.read('manifest.json'))['results']['headless']=='success','original archive identity')
        lib=Path('nomnomuwu/build/libs')
        lib.mkdir(parents=True,exist_ok=False)
        (lib/name).write_bytes(jar)
        (lib/'provenance.json').write_bytes(record)
        (work/'archive.sha256').write_text(sha(jar)+'  '+str(lib/name)+chr(10))
        require(sha(patch)==patch_hash and len(patch)<400000,'patch identity')
        files=[line.split(' ')[2][2:] for line in patch.decode().splitlines() if line.startswith('diff --git ')]
        require(0<len(files)<40 and all(re.fullmatch(r'nomnomuwu/(?:src/(?:main|connected|gametest)/[a-zA-Z0-9_/.-]+|(?:build|connected)\.gradle|scripts/(?:audit_jar|run_diversity)\.py)',p) and '..' not in p for p in files),'unexpected patch scope')
        for args in (['--check'],[]):
            subprocess.run(['git','apply',*args,'-'],input=patch,check=True,stdout=subprocess.DEVNULL,stderr=subprocess.DEVNULL)
        require(set(subprocess.check_output(['git','diff','--name-only']).decode().splitlines())<=set(files),'unexpected tracked changes')
        print('Authenticated patch and verified prior production archive ready on isolated checkout')
    elif sys.argv[1]=='pack':
        mod=Path('nomnomuwu'); root=mod/'run-connected'; shared=root/'shared'
        result=io.BytesIO()
        manifest={'run_id':run,'fixture_commit':commit,'patch_sha256':patch_hash,'results':{},'screenshots':[],'files':{}}
        with zipfile.ZipFile(result,'w',zipfile.ZIP_DEFLATED) as z:
            def keep(p,name):
                if p.is_file() and not p.is_symlink():
                    b=p.read_bytes();z.writestr(name,b);manifest['files'][name]=dict(bytes=len(b),sha256=sha(b))
            for key in ('build','headless','connected','audit'):
                manifest['results'][key]=os.environ.get('OUT_'+key.upper(),'missing')
            for p in (mod/'build/libs').glob('*.jar'):
                if not p.name.endswith('-sources.jar'): keep(p,p.name)
            keep(mod/'build/libs/provenance.json','results/provenance.json')
            keep(mod/'run-gametest/runtime-proof.json','results/headless-runtime.json')
            keep(shared/'supervisor-result.json','results/supervisor.json')
            keep(shared/'selected-diagnostics.json','results/selected-diagnostics.json')
            for phase in ('seed','restored'):
                for name in ('server-result','client-a-result','client-b-result','runtime-server','runtime-a','runtime-b','server-stopped','failure-a','failure-b'):
                    keep(shared/phase/(name+'.json'),'results/'+phase+'/'+name+'.json')
            for role in ('a','b'):
                for png in sorted((root/role/'screenshots').glob('*.png')):
                    require(re.fullmatch(r'[0-9]{2}-[a-z0-9-]+\.png',png.name) is not None,'capture name')
                    name='screenshots/'+role+'/'+png.name; keep(png,name)
                    manifest['screenshots'].append({'client':role,'file':name,'source':'original Minecraft framebuffer'})
            lines=[]
            for path in [work/'build.log',work/'headless.log',work/'connected.log',work/'audit.log']:
                if not path.exists(): continue
                for line in path.read_text(errors='replace').splitlines():
                    if not re.search(r'error:|[.]java:\d+:|^\s*(symbol:|location:)|NOM_DIVERSITY_HEALTH|tests (?:completed|passed)|required tests|NOMNOM_RESTART_|^FAILURE:|^> Task .*FAILED|^\* What went wrong|^Execution failed|^Caused by:|GameTestAssertException|test failed|[Ee]xpected .*got|^> Could not|^> No matching',line): continue
                    if re.search(r'token|password|authorization|secret|https?://|--username|uuid',line,re.I): continue
                    line=re.sub(r'\b[0-9a-fA-F]{8}(?:-[0-9a-fA-F]{4}){3}-[0-9a-fA-F]{12}\b','<fixture>',line)
                    lines.append(line[:450])
            z.writestr('results/checks.txt','\n'.join(lines[:150]))
            z.writestr('manifest.json',json.dumps(manifest,indent=2))
        nonce=os.urandom(12)
        packet=nonce+AESGCM((work/'reply').read_bytes()).encrypt(nonce,result.getvalue(),aad)
        (work/'receipt.bin').write_bytes(packet)
        (work/'reply').unlink()
        print('Sealed test results and original captures',len(manifest['screenshots']))
