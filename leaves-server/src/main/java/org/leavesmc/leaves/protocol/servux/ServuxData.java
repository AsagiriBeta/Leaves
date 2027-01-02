package org.leavesmc.leaves.protocol.servux;

import io.netty.buffer.ByteBufInputStream;
import io.netty.buffer.ByteBufOutputStream;
import io.netty.handler.codec.EncoderException;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.ReportedNbtException;
import net.minecraft.nbt.Tag;
import net.minecraft.network.FriendlyByteBuf;

import java.io.DataInputStream;
import java.io.IOException;
import java.util.zip.GZIPInputStream;

/** Servux DataByteBufUtils framing. Handshakes still use vanilla network NBT. */
public final class ServuxData {
    private ServuxData() {}

    public static void write(FriendlyByteBuf out, CompoundTag tag) {
        int start = out.writerIndex();
        out.writeInt(0);
        try {
            NbtIo.writeCompressed(tag, new ByteBufOutputStream(out));
            out.setInt(start, out.writerIndex() - start - Integer.BYTES);
        } catch (IOException e) {
            out.writerIndex(start);
            throw new EncoderException("Cannot encode Servux data", e);
        }
    }

    public static CompoundTag read(FriendlyByteBuf in, long limit) {
        if (in.readableBytes() < Integer.BYTES || in.readInt() != in.readableBytes()) {
            ServuxProtocol.skipRemaining(in);
            return new CompoundTag();
        }
        var frame = in.readSlice(in.readableBytes());
        try (var raw = new ByteBufInputStream(frame);
             var stream = new DataInputStream(frame.readableBytes() >= 2 && frame.getUnsignedShort(0) == 0x1f8b
                 ? new GZIPInputStream(raw) : raw)) {
            Tag root = NbtIo.readUnnamedTag(stream, new NbtAccounter(limit, 512));
            if (root instanceof CompoundTag compound && stream.read() == -1) {
                return compound;
            }
        } catch (IOException | ReportedNbtException | net.minecraft.nbt.NbtException malformed) {
            ServuxProtocol.LOGGER.debug("Invalid Servux data frame", malformed);
        }
        return new CompoundTag();
    }
}
