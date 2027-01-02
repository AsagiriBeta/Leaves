package org.leavesmc.leaves.protocol.servux;

import io.netty.buffer.Unpooled;
import net.minecraft.SharedConstants;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.world.level.ChunkPos;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.leavesmc.leaves.protocol.servux.litematics.ServuxLitematicsProtocol.ServuxLitematicaPayload;

import static org.junit.jupiter.api.Assertions.*;

class ServuxDataTestSuite {
    @BeforeAll
    static void init() {
        SharedConstants.tryDetectVersion();
    }

    @Test
    void bulkRequestPreservesTaskAndHeightRange() {
        var packet = new FriendlyByteBuf(Unpooled.buffer());
        try {
            var tag = new CompoundTag();
            tag.putString("Task", "BulkEntityRequest");
            tag.putInt("minY", -64);
            tag.putInt("maxY", 319);
            var pos = new ChunkPos(-7, 32);
            packet.writeVarInt(7);
            packet.writeChunkPos(pos);
            ServuxData.write(packet, tag);
            var decoded = ServuxLitematicaPayload.CODEC.decode(packet);
            assertEquals(pos, decoded.getChunkPos());
            assertEquals(tag, decoded.getCompound());
            assertFalse(packet.isReadable());
        } finally {
            packet.release();
        }
    }

    @Test
    void loggerAndMetadataUseDistinctFormats() {
        for (int id : new int[]{2, 8}) {
            var frame = new FriendlyByteBuf(Unpooled.buffer());
            try {
                var tag = new CompoundTag();
                tag.putBoolean("TPS", true);
                frame.writeVarInt(id);
                if (id == 2) frame.writeNbt(tag);
                else ServuxData.write(frame, tag);
                var decoded = ServuxHudDataProtocol.HudDataPayload.CODEC.decode(frame);
                assertEquals(tag, decoded.nbt());
                assertFalse(frame.isReadable());
            } finally {
                frame.release();
            }
        }
    }

    @Test
    void pasteAndStructureTagsRespectLimitsAndFraming() {
        var frame = new FriendlyByteBuf(Unpooled.buffer());
        try {
            var tag = new CompoundTag();
            tag.putString("Task", "LitematicaPaste");
            tag.putByteArray("Data", new byte[4096]);
            ServuxData.write(frame, tag);
            assertEquals(tag, ServuxData.read(new FriendlyByteBuf(frame.duplicate()), 65536));
            assertTrue(ServuxData.read(new FriendlyByteBuf(frame.duplicate()), 128).isEmpty());
            frame.writeByte(0);
            assertTrue(ServuxData.read(frame, 65536).isEmpty());
            assertFalse(frame.isReadable());
        } finally {
            frame.release();
        }
    }
}
