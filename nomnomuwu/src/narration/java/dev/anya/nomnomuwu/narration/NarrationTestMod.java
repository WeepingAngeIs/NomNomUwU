package dev.anya.nomnomuwu.narration;

import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.neoforge.common.NeoForge;

@Mod("nomnomuwu_narration")
public final class NarrationTestMod {
    public NarrationTestMod(IEventBus bus) {
        if (Boolean.getBoolean("nomnomuwu.narration") && FMLEnvironment.dist == Dist.DEDICATED_SERVER) {
            NeoForge.EVENT_BUS.addListener(NarrationServer::started);
            NeoForge.EVENT_BUS.addListener(NarrationServer::tick);
        }
    }
}
