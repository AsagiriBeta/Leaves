package org.leavesmc.leaves.protocol;

import io.netty.buffer.Unpooled;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.core.RegistryAccess;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.leavesmc.leaves.protocol.jade.payload.ClientHandshakePayload;

import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.*;

class ClientPayloadTestSuite {
    @BeforeAll
    static void init() {
        SharedConstants.tryDetectVersion();
    }

    @SuppressWarnings("unchecked")
    private static <T> void check(T expected, Consumer<RegistryFriendlyByteBuf> write) throws Exception {
        var field = expected.getClass().getDeclaredField("CODEC");
        field.setAccessible(true);
        var codec = (StreamCodec<RegistryFriendlyByteBuf, T>) field.get(null);
        var data = new RegistryFriendlyByteBuf(Unpooled.buffer(), RegistryAccess.EMPTY);
        try {
            write.accept(data);
            assertEquals(expected, codec.decode(data));
            assertFalse(data.isReadable());
        } finally {
            data.release();
        }
    }

    @Test
    void pcaEntityAndBlock() throws Exception {
        check(new PcaSyncProtocol.SyncEntityPayload(300), b -> b.writeInt(300));
        var pos = new BlockPos(-132, -22, 768);
        check(new PcaSyncProtocol.SyncBlockEntityPayload(pos), b -> b.writeBlockPos(pos));
    }

    @Test
    void carpetHandshake() throws Exception {
        var tag = new CompoundTag();
        tag.putString("Hello", "26.2");
        check(new CarpetServerProtocol.CarpetPayload(tag), b -> b.writeNbt(tag));
    }

    @Test
    void jadeHandshake() throws Exception {
        check(new ClientHandshakePayload("26.2"), b -> b.writeUtf("26.2"));
    }
}
