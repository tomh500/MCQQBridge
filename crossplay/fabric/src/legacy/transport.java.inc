    private static final ResourceLocation GAL_CHANNEL = new ResourceLocation(GalPacket.CLIENT_CHANNEL);
    private static final ResourceLocation PROBE_CHANNEL = new ResourceLocation(ProbeFrame.CLIENT_CHANNEL);

    private void registerTransport() {
        ClientPlayNetworking.registerGlobalReceiver(PROBE_CHANNEL, (client, handler, buffer, sender) -> {
            byte[] bytes = readPayload(buffer, ProbeFrame.MAX_BYTES);
            client.execute(() -> receiveProbe(bytes));
        });
        ClientPlayNetworking.registerGlobalReceiver(GAL_CHANNEL, (client, handler, buffer, sender) -> {
            byte[] bytes = readPayload(buffer, GalPacket.MAX_FRAME);
            client.execute(() -> receiveGal(client, bytes));
        });
        // CONFIGURATION_RECEIVER
    }

    private static byte[] readPayload(FriendlyByteBuf buffer, int maximum) {
        int size = buffer.readableBytes();
        if (size > maximum) {
            return new byte[0];
        }
        byte[] bytes = new byte[size];
        buffer.readBytes(bytes);
        return bytes;
    }

    private static boolean canSendGal() {
        return ClientPlayNetworking.canSend(GAL_CHANNEL);
    }

    private static boolean canSendProbe() {
        return ClientPlayNetworking.canSend(PROBE_CHANNEL);
    }

    private static void sendGal(byte[] bytes) {
        ClientPlayNetworking.send(GAL_CHANNEL, new FriendlyByteBuf(Unpooled.wrappedBuffer(bytes)));
    }

    private static void sendProbe(byte[] bytes) {
        ClientPlayNetworking.send(PROBE_CHANNEL, new FriendlyByteBuf(Unpooled.wrappedBuffer(bytes)));
    }
