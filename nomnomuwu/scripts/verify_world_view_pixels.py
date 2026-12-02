#!/usr/bin/env python3
"""Compare original Minecraft PNG pixels; never modify or synthesize captures."""
import json
from pathlib import Path
import struct
import zlib

ROOT = Path(__file__).resolve().parents[1]
RUN = ROOT / 'run-narration'
SHARED = RUN / 'shared'


def require(condition, message):
    if not condition: raise RuntimeError(message)


def png(path):
    data = path.read_bytes()
    require(data[:8] == b'\x89PNG\r\n\x1a\n', 'ORIGINAL_PNG_REQUIRED')
    offset, compressed, header = 8, bytearray(), None
    while offset < len(data):
        size = struct.unpack_from('>I', data, offset)[0]; kind = data[offset + 4:offset + 8]
        value = data[offset + 8:offset + 8 + size]
        require(zlib.crc32(kind + value) & 0xffffffff == struct.unpack_from('>I', data, offset + 8 + size)[0],
                'PNG_CRC_MISMATCH')
        if kind == b'IHDR': header = struct.unpack('>IIBBBBB', value)
        if kind == b'IDAT': compressed.extend(value)
        offset += size + 12
        if kind == b'IEND': break
    require(header is not None, 'PNG_HEADER_MISSING')
    width, height, depth, color, compression, filtering, interlace = header
    require(depth == 8 and color in (2, 6) and compression == filtering == interlace == 0,
            'UNSUPPORTED_ORIGINAL_PNG_FORMAT')
    channels = 3 if color == 2 else 4; stride = width * channels
    raw = zlib.decompress(compressed)
    require(len(raw) == height * (stride + 1), 'PNG_PIXEL_BYTES_MISMATCH')
    rows, previous, offset = [], bytearray(stride), 0
    for _ in range(height):
        mode = raw[offset]; row = bytearray(raw[offset + 1:offset + 1 + stride]); offset += stride + 1
        require(mode in range(5), 'PNG_FILTER_INVALID')
        for x in range(stride):
            a = row[x - channels] if x >= channels else 0
            b = previous[x]; c = previous[x - channels] if x >= channels else 0
            if mode == 1: predictor = a
            elif mode == 2: predictor = b
            elif mode == 3: predictor = (a + b) // 2
            elif mode == 4:
                p = a + b - c; pa, pb, pc = abs(p - a), abs(p - b), abs(p - c)
                predictor = a if pa <= pb and pa <= pc else b if pb <= pc else c
            else: predictor = 0
            row[x] = (row[x] + predictor) & 255
        rows.append(bytes(row)); previous = row
    return width, height, channels, rows


def compare(a, b, bounds):
    require(a[:2] == b[:2], 'WORLD_CONTROL_SIZE_MISMATCH')
    left, top, right, bottom = bounds
    require(0 <= left < right <= a[0] and 0 <= top < bottom <= a[1], 'INVALID_WORLD_REGION')
    same, changed, count, difference = 0, 0, 0, 0
    colors = set()
    for y in range(top, bottom):
        for x in range(left, right):
            p = a[3][y][x * a[2]:x * a[2] + 3]; q = b[3][y][x * b[2]:x * b[2] + 3]
            delta = max(abs(p[i] - q[i]) for i in range(3))
            same += delta <= 8; changed += delta > 20; count += 1
            difference += sum(abs(p[i] - q[i]) for i in range(3))
            colors.add(p)
    return {'region_pixels': bounds, 'pixels': count, 'matching_fraction_with_8_level_tolerance': same / count,
            'changed_fraction_over_20_levels': changed / count, 'mean_absolute_channel_difference': difference / (count * 3),
            'unique_world_colors': len(colors)}


def regions(capture):
    facts = capture['uiFacts']; frame = facts['frame']
    sx, sy = capture['width'] / facts['guiWidth'], capture['height'] / facts['guiHeight']
    # Sample real world, clear of vanilla login toasts and fading chat/HUD.
    # Vanilla lightmap flicker gets an explicit small tolerance, never a darkening exemption.
    top, bottom = int(capture['height'] * .30), int(capture['height'] * .75)
    return {
        'left': [int(4 * sx), top, int((frame['x'] - 6) * sx), bottom],
        'right': [int((frame['x'] + frame['width'] + 6) * sx), top, int((facts['guiWidth'] - 4) * sx), bottom],
    }


def main():
    client = json.loads((SHARED / 'client-result.json').read_text())
    require(client['status'] == 'passed' and client['worldViewMode'], 'COMPLETED_WORLD_VIEW_CLIENT_REQUIRED')
    captures = {c['file']: c for c in client['captures']}
    images = {name: png(RUN / 'client/screenshots' / name) for name in captures}
    controls = {}
    for name, capture in captures.items():
        f = capture['uiFacts']
        if f['screen'] == 'world': controls[(f['guiWidth'], f['guiHeight'], f['sceneState'])] = name
    comparisons, live = [], []
    for name, capture in captures.items():
        facts = capture['uiFacts']
        if facts['screen'] == 'world': continue
        key = facts['guiWidth'], facts['guiHeight'], facts['sceneState']
        require(key in controls, 'MATCHING_UNOCCLUDED_WORLD_CONTROL_MISSING')
        control = captures[controls[key]]['uiFacts']
        for axis in ('cameraYaw', 'cameraPitch'):
            require(axis in facts and axis in control and abs(facts[axis] - control[axis]) < .01,
                    'WORLD_CONTROL_CAMERA_DRIFT')
        for side, area in regions(capture).items():
            result = compare(images[name], images[controls[key]], area)
            result.update(capture=name, control=controls[key], side=side)
            require(result['unique_world_colors'] >= 16, 'EXPOSED_WORLD_REGION_NOT_VISUALLY_DISTINCT')
            require(result['matching_fraction_with_8_level_tolerance'] >= .995
                    and result['mean_absolute_channel_difference'] <= 3, 'WORLD_TINT_BLUR_OR_OBSTRUCTION_' + name)
            comparisons.append(result)
    for case in ('normal', 'compact'):
        before, after = case + '-03-cookbook.png', case + '-04-live-world.png'
        require(captures[after]['uiFacts']['gameTime'] > captures[before]['uiFacts']['gameTime'] + 5,
                'WORLD_TICKS_NOT_ADVANCING_BEHIND_BOOK')
        for side, area in regions(captures[before]).items():
            result = compare(images[before], images[after], area)
            result.update(before=before, after=after, side=side)
            require(result['changed_fraction_over_20_levels'] >= .01, 'LIVE_WORLD_CHANGE_NOT_VISIBLE_' + case + '_' + side)
            live.append(result)
    result = {'status': 'passed', 'screenshots_checked': len(captures),
              'outside_book_comparisons': comparisons, 'live_world_comparisons': live,
              'method': 'Original unmodified PNG pixels against same-resolution, same-state closed-book world controls; no compositing',
              'world_only_region': 'Central 30%-75% of image height in both side margins, excluding vanilla toasts and chat/HUD',
              'lighting_tolerance': 'At least 99.5% of pixels within 8 levels per channel; mean difference at most 3/255',
              'maximum_book_width_fraction': .85, 'minimum_world_margin_gui_pixels': 24}
    (SHARED / 'world-pixel-result.json').write_text(json.dumps(result, indent=2) + '\n')
    print('NOMNOM_WORLD_PIXELS_PASS comparisons=' + str(len(comparisons)) + ' live=' + str(len(live)))


if __name__ == '__main__': main()
