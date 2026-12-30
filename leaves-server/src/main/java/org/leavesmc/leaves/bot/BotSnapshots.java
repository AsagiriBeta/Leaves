package org.leavesmc.leaves.bot;

import net.minecraft.core.UUIDUtil;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import org.leavesmc.leaves.util.TagUtil;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

final class BotSnapshots {
    enum State { ACTIVE, RESUME, STORED, EXPIRED, OFFLINE, ARCHIVED, RESTORING }

    record Entry(String name, UUID id, UUID owner, State state, long since, long created, int priority) {
        static Entry parse(CompoundTag tag) {
            return new Entry(tag.getString("name").orElseThrow(), tag.read("id", UUIDUtil.CODEC).orElseThrow(),
                tag.read("owner", UUIDUtil.CODEC).orElseThrow(), State.valueOf(tag.getString("state").orElseThrow()),
                tag.getLong("since").orElseThrow(), tag.getLong("created").orElseThrow(), tag.getIntOr("priority", 0));
        }
    }

    private final Path directory;
    private final Map<String, Entry> index = new HashMap<>();

    BotSnapshots(Path directory) throws IOException {
        this.directory = Files.createDirectories(directory);
        try (var files = Files.newDirectoryStream(directory, "*.dat")) {
            for (Path file : files) {
                Entry entry = Entry.parse(read(file));
                if (!file.equals(path(entry.id())) || index.put(key(entry.name()), entry) != null) {
                    throw new IOException("Conflicting bot snapshot " + file);
                }
            }
        }
    }

    private Path path(UUID id) {
        return directory.resolve(id + ".dat");
    }

    private static String key(String name) {
        return name.toLowerCase(Locale.ROOT);
    }

    Entry get(String name) {
        return index.get(key(name));
    }

    java.util.List<Entry> entries() {
        return java.util.List.copyOf(index.values());
    }

    private static CompoundTag read(Path path) throws IOException {
        return NbtIo.readCompressed(path, NbtAccounter.unlimitedHeap());
    }

    CompoundTag read(Entry entry) throws IOException {
        CompoundTag data = read(path(entry.id()));
        if (!Entry.parse(data).equals(entry)) throw new IOException("Snapshot changed for " + entry.name());
        return data;
    }

    void save(ServerBot bot, State state) throws IOException {
        CompoundTag data = new CompoundTag();
        data.putString("name", bot.createState.fullName());
        data.store("id", UUIDUtil.CODEC, bot.getUUID());
        data.store("owner", UUIDUtil.CODEC, bot.createPlayer);
        data.putLong("created", bot.policyCreated);
        data.putInt("priority", bot.policyPriority);
        data.put("entity", TagUtil.saveEntityWithoutId(bot));
        transition(data, state);
    }

    void transition(CompoundTag data, State state) throws IOException {
        data.putString("state", state.name());
        data.putLong("since", System.currentTimeMillis());
        write(data);
    }

    void write(CompoundTag data) throws IOException {
        Entry entry = Entry.parse(data);
        BotDataStorage.writeSnapshot(data, path(entry.id()));
        index.put(key(entry.name()), entry);
    }

    void forget(ServerBot bot) throws IOException {
        Files.deleteIfExists(path(bot.getUUID()));
        index.remove(key(bot.createState.fullName()));
    }
}
