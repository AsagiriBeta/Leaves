package org.leavesmc.leaves.bot;

import net.minecraft.core.UUIDUtil;
import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class BotPolicyTestSuite {
    @Test
    void inheritedPermissionsDoNotStack() {
        var tiers = List.of(5, 1, 3, 10);
        var nodes = Set.of("leaves.bot.limit.3", "leaves.bot.limit.1", "leaves.bot.storage.10", "leaves.bot.offline");
        assertEquals(new BotRights(3, 10, true, false), BotRights.resolve(tiers, nodes::contains));
        assertEquals(new BotRights(0, 0, false, false), BotRights.resolve(tiers, node -> false));
        assertEquals(Integer.MAX_VALUE, BotRights.resolve(tiers, "leaves.bot.limit.unlimited"::equals).limit());
    }

    @Test
    void restartAndStaleReads(@TempDir Path directory) throws Exception {
        var snapshots = new BotSnapshots(directory);
        var data = new CompoundTag();
        var owner = UUID.randomUUID();
        data.store("owner", UUIDUtil.CODEC, owner);
        data.store("id", UUIDUtil.CODEC, UUID.randomUUID());
        data.putLong("created", 123);
        data.putString("name", "FarmBot");
        var entity = new CompoundTag();
        entity.putInt("diamonds", 13);
        data.put("entity", entity);
        snapshots.transition(data, BotSnapshots.State.EXPIRED);
        var old = snapshots.get("farmbot");
        assertEquals(owner, old.owner());
        snapshots.transition(data, BotSnapshots.State.RESTORING);
        var restarted = new BotSnapshots(directory);
        assertThrows(java.io.IOException.class, () -> restarted.read(old));
        var current = restarted.get("FARMBOT");
        assertEquals(BotSnapshots.State.RESTORING, current.state());
        assertEquals(1, restarted.entries().size());
        assertEquals(entity, restarted.read(current).getCompoundOrEmpty("entity"));
    }
}
