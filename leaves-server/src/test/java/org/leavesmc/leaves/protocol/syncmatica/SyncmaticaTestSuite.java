package org.leavesmc.leaves.protocol.syncmatica;

import io.netty.buffer.Unpooled;
import net.minecraft.network.FriendlyByteBuf;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class SyncmaticaTestSuite {
    @Test
    void repeatedSendsPreserveEverySubchannelAndBody() {
        for (PacketType type : PacketType.values()) {
            var body = new FriendlyByteBuf(Unpooled.buffer());
            try {
                body.writeByte(0).writeInt(42);
                body.readByte();
                var packet = new SyncmaticaPayload(type.identifier, body);
                for (int attempt = 0; attempt < 2; attempt++) {
                    var frame = new FriendlyByteBuf(Unpooled.buffer());
                    try {
                        SyncmaticaPayload.CODEC.encode(frame, packet);
                        assertEquals(1, body.readerIndex());
                        var decoded = SyncmaticaPayload.CODEC.decode(frame);
                        try {
                            assertEquals(type.identifier, decoded.packetType());
                            assertEquals(42, decoded.data().readInt());
                            assertFalse(decoded.data().isReadable());
                            assertFalse(frame.isReadable());
                        } finally {
                            decoded.data().release();
                        }
                    } finally {
                        frame.release();
                    }
                }
            } finally {
                body.release();
            }
        }
    }
}
