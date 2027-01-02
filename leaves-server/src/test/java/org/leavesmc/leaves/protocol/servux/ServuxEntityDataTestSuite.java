package org.leavesmc.leaves.protocol.servux;

import io.netty.buffer.Unpooled;
import net.minecraft.SharedConstants;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.FriendlyByteBuf;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.leavesmc.leaves.protocol.servux.ServuxEntityDataProtocol.EntityDataPayload;

import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.util.zip.GZIPInputStream;

import static org.junit.jupiter.api.Assertions.*;
import static org.leavesmc.leaves.protocol.servux.ServuxEntityDataProtocol.EntityDataPayloadType.*;

class ServuxEntityDataTestSuite {
    @BeforeAll
    static void init() {
        SharedConstants.tryDetectVersion();
    }

    @Test
    void queryExtensionsAreValidatedByContent() {
        for (var type : java.util.List.of(PACKET_C2S_BLOCK_ENTITY_REQUEST, PACKET_C2S_ENTITY_REQUEST)) {
            for (byte[] suffix : new byte[][]{{}, {Tag.TAG_COMPOUND, Tag.TAG_END}, {0, 0}, {10}, {10, 0, 1}}) {
                var frame = new FriendlyByteBuf(Unpooled.buffer());
                try {
                    frame.writeVarInt(type.type);
                    if (type == PACKET_C2S_BLOCK_ENTITY_REQUEST) {
                        frame.writeLong(42);
                    } else {
                        frame.writeVarInt(300);
                    }
                    frame.writeBytes(suffix);
                    boolean valid = suffix.length == 0 || java.util.Arrays.equals(suffix, new byte[]{10, 0});
                    assertEquals(valid ? type : IGNORED, EntityDataPayload.CODEC.decode(frame).packetType);
                    assertFalse(frame.isReadable());
                } finally {
                    frame.release();
                }
            }
        }
    }

    @Test
    void truncatedOrWrongDirectionDoesNotDispatch() {
        for (int id : new int[]{1, 3, 4, 5, 6, 99}) {
            var frame = new FriendlyByteBuf(Unpooled.buffer());
            try {
                frame.writeVarInt(id);
                assertEquals(IGNORED, EntityDataPayload.CODEC.decode(frame).packetType);
                assertFalse(frame.isReadable());
            } finally {
                frame.release();
            }
        }
    }

    @Test
    void responseHasLengthAndGzipNamedCompound() throws IOException {
        var out = new FriendlyByteBuf(Unpooled.buffer());
        try {
            var tag = new CompoundTag();
            tag.putInt("test", 42);
            out.writeByte(5);
            ServuxData.write(out, tag);
            assertEquals(5, out.readByte());
            assertEquals(out.readInt(), out.readableBytes());
            byte[] bytes = new byte[out.readableBytes()];
            out.readBytes(bytes);
            try (var in = new DataInputStream(new GZIPInputStream(new ByteArrayInputStream(bytes)))) {
                assertEquals(Tag.TAG_COMPOUND, in.readByte());
                assertEquals("", in.readUTF());
                assertEquals(Tag.TAG_INT, in.readByte());
                assertEquals("test", in.readUTF());
                assertEquals(42, in.readInt());
                assertEquals(Tag.TAG_END, in.readByte());
                assertEquals(-1, in.read());
            }
        } finally {
            out.release();
        }
    }
}
