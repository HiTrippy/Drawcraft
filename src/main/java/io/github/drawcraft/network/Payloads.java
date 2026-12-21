package io.github.drawcraft.network;

import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/** One packet per direction; the contents are described by {@link Wire}. */
public final class Payloads {
    private Payloads() {}

    private static final int MAX_TO_CLIENT = 1 << 20;
    private static final int MAX_TO_SERVER = 1 << 17;

    public record ToClient(byte[] data) implements CustomPacketPayload {
        public static final Type<ToClient> TYPE = new Type<>(Identifier.fromNamespaceAndPath("drawcraft", "s2c"));
        public static final StreamCodec<FriendlyByteBuf, ToClient> CODEC = StreamCodec.ofMember(
                (value, buf) -> buf.writeByteArray(value.data()),
                buf -> new ToClient(buf.readByteArray(MAX_TO_CLIENT)));

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    public record ToServer(byte[] data) implements CustomPacketPayload {
        public static final Type<ToServer> TYPE = new Type<>(Identifier.fromNamespaceAndPath("drawcraft", "c2s"));
        public static final StreamCodec<FriendlyByteBuf, ToServer> CODEC = StreamCodec.ofMember(
                (value, buf) -> buf.writeByteArray(value.data()),
                buf -> new ToServer(buf.readByteArray(MAX_TO_SERVER)));

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    public static void register() {
        PayloadTypeRegistry.clientboundPlay().registerLarge(ToClient.TYPE, ToClient.CODEC, MAX_TO_CLIENT + 16);
        PayloadTypeRegistry.serverboundPlay().registerLarge(ToServer.TYPE, ToServer.CODEC, MAX_TO_SERVER + 16);
    }
}
