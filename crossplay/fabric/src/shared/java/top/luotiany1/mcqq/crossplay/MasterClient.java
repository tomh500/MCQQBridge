package top.luotiany1.mcqq.crossplay;

import net.fabricmc.api.ClientModInitializer;

interface MasterClient extends ClientModInitializer {
    GalApi<?> getApi();

    Object getPeer();
}
