        net.fabricmc.fabric.api.client.networking.v1.ClientConfigurationNetworking
                .registerGlobalReceiver(GAL_CHANNEL, (client, handler, buffer, sender) -> {
                    if (Arrays.equals(readPayload(buffer, GalPacket.MAX_FRAME), RESET)) {
                        client.execute(() -> resetSession(client));
                    }
                });
