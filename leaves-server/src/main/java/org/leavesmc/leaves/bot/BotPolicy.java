package org.leavesmc.leaves.bot;

import com.mojang.logging.LogUtils;
import net.minecraft.nbt.CompoundTag;
import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;
import org.bukkit.command.ConsoleCommandSender;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.leavesmc.leaves.LeavesConfig;
import org.leavesmc.leaves.event.bot.BotRemoveEvent;
import org.leavesmc.leaves.plugin.MinecraftInternalPlugin;
import org.slf4j.Logger;

import java.io.File;
import java.io.IOException;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

import static org.leavesmc.leaves.bot.BotSnapshots.*;

public final class BotPolicy {
    private static final Logger LOG = LogUtils.getLogger();
    private static final File FILE = new File("config/leaves-bot-policy.yml");
    private final BotList list;
    private final YamlConfiguration config = new YamlConfiguration();
    private final Map<UUID, Long> deadlines = new HashMap<>();
    private final Set<UUID> offline = new HashSet<>();
    private final Map<UUID, Long> nextCheck = new HashMap<>();
    private final Set<UUID> pending = new HashSet<>();
    private final Set<String> locked = new HashSet<>();
    private final Set<String> cold = new HashSet<>();
    private final Map<UUID, BotRights> offlineRights = new HashMap<>();
    private final BotSnapshots store;
    private final List<Integer> tiers;
    private final boolean luckPerms;
    private long nextScan;

    BotPolicy(BotList list, Path directory) {
        this.list = list;
        try {
            if (FILE.exists()) config.load(FILE);
            config.addDefault("enabled", false);
            config.addDefault("permissions.provider", "luckperms");
            config.addDefault("quota.global-limit", 50);
            config.addDefault("quota.allowed-limits", List.of(1, 2, 3, 5, 8, 10, 20, 30));
            config.addDefault("expiration.check-interval-seconds", 60);
            config.addDefault("expiration.grace-period-seconds", 600);
            config.addDefault("offline.logout-grace-seconds", 300);
            config.addDefault("suspension.retention-days", 30);
            config.addDefault("suspension.auto-restore", false);
            config.addDefault("ownership.allow-trust", true);
            config.addDefault("failure-protection.retry-seconds", 30);
            config.addDefault("audit.enabled", true);
            config.options().copyDefaults(true);
            if (!FILE.exists()) config.save(FILE);
            tiers = List.copyOf(config.getIntegerList("quota.allowed-limits"));
            luckPerms = "luckperms".equals(config.getString("permissions.provider"));
            if (config.getBoolean("enabled") && (tiers.isEmpty() || tiers.stream().anyMatch(n -> n < 1)
                || (!luckPerms && !"bukkit".equals(config.getString("permissions.provider")))
                || config.getInt("quota.global-limit") < 1)) throw new IOException("Invalid bot policy");
            store = config.getBoolean("enabled") ? new BotSnapshots(directory) : null;
            if (enabled()) {
                for (Entry entry : store.entries()) {
                    if (entry.state() == State.ACTIVE || entry.state() == State.RESTORING) {
                        cold.add(entry.name());
                        LOG.warn("Unclean bot snapshot {}, inspect before /botadmin recover", entry.name());
                    }
                }
            }
        } catch (Exception error) {
            throw new IllegalStateException("Cannot initialize " + FILE, error);
        }
    }

    public boolean enabled() {
        return store != null;
    }

    private void audit(String action, String name, UUID owner) {
        if (config.getBoolean("audit.enabled")) LOG.info("[BotPolicy] {} bot={} owner={}", action, name, owner);
    }

    public static boolean admin(CommandSender sender) {
        return sender instanceof ConsoleCommandSender || sender.hasPermission("leaves.bot.admin");
    }

    public boolean access(CommandSender sender, ServerBot bot, boolean allowTrust) {
        if (!enabled() || admin(sender) || sender.hasPermission("leaves.bot.manage.others")) return true;
        if (!(sender instanceof Player player)) return false;
        UUID id = player.getUniqueId();
        return id.equals(bot.createPlayer) || (allowTrust && config.getBoolean("ownership.allow-trust") && bot.trusted.contains(id));
    }

    private BotRights rights(Player player) {
        return BotRights.resolve(tiers, player::hasPermission);
    }

    private boolean available() {
        return !luckPerms || Bukkit.getPluginManager().isPluginEnabled("LuckPerms");
    }

    private Stream<ServerBot> active(UUID owner) {
        return list.bots.stream().filter(bot -> owner.equals(bot.createPlayer));
    }

    private long stored(UUID owner) {
        return store.entries().stream().filter(e -> e.owner().equals(owner) && e.state() == State.STORED).count();
    }

    private boolean capacity(UUID owner, BotRights rights) {
        return rights != null && active(owner).count() < rights.limit()
            && list.bots.size() < Math.min(config.getInt("quota.global-limit"), LeavesConfig.modify.fakeplayer.limit);
    }

    boolean reserved(String name) {
        return enabled() && store.get(name) != null;
    }

    boolean admit(ServerBot bot, boolean loading) {
        if (!enabled()) return true;
        if (!Bukkit.isPrimaryThread()) throw new IllegalStateException("Bot placement requires the server thread");
        String name = bot.createState.fullName();
        String lower = name.toLowerCase(Locale.ROOT);
        if (Bukkit.getPlayerExact(name) != null || list.getBotByName(name) != null || list.getBot(bot.getUUID()) != null) return false;
        if (loading && store.get(name) != null && (!locked.contains(name) || store.get(name).state() != State.RESTORING)) return false;
        if (!loading && (store.get(name) != null || list.getManualSavedBotList().contains(lower)
            || list.getResumeBotList().contains(lower))) return false;
        if (list.bots.size() >= Math.min(config.getInt("quota.global-limit"), LeavesConfig.modify.fakeplayer.limit)) return false;
        if (bot.createPlayer == null) return !(bot.createState.creator() instanceof Player);
        Player player = Bukkit.getPlayer(bot.createPlayer);
        if (!available() || (player == null && !loading)) {
            if (player != null) player.sendMessage("权限服务暂不可用，请稍后重试。");
            return false;
        }
        if (!loading && bot.createState.creator() instanceof Player creator
            && (!creator.isOnline() || !creator.getUniqueId().equals(bot.createPlayer)
            || !org.leavesmc.leaves.command.bot.BotCommand.hasPermission(player, "create"))) return false;
        BotRights effective = player == null ? offlineRights.get(bot.createPlayer) : rights(player);
        if (!capacity(bot.createPlayer, effective)) {
            if (player != null) player.sendMessage("假人额度不足，请使用 /bot quota 查看。");
            return false;
        }
        return true;
    }

    boolean checkpoint(ServerBot bot, State state) {
        try {
            store.save(bot, state);
            if (state != State.ACTIVE) audit(state.name(), bot.createState.fullName(), bot.createPlayer);
            return true;
        } catch (Exception error) {
            LOG.error("Could not save bot {}", bot.getScoreboardName(), error);
            return false;
        }
    }

    void created(ServerBot bot) {
        audit("CREATE", bot.createState.fullName(), bot.createPlayer);
    }

    boolean managed(ServerBot bot) {
        return enabled() && bot.createPlayer != null;
    }

    boolean beforeRemove(ServerBot bot, boolean save, boolean resume) {
        if (!managed(bot)) return true;
        if (save) {
            State state = bot.suspendState != null ? bot.suspendState : resume ? State.RESUME : State.STORED;
            if (state == State.STORED && bot.suspendState == null) {
                Player owner = Bukkit.getPlayer(bot.createPlayer);
                if (owner == null || stored(bot.createPlayer) >= rights(owner).storage()) return false;
            }
            bot.closeBotViewers();
            if (bot.containerMenu != bot.inventoryMenu) bot.closeContainer();
            return checkpoint(bot, state);
        }
        try {
            store.forget(bot);
            audit("REMOVE", bot.getScoreboardName(), bot.createPlayer);
            return true;
        } catch (IOException error) {
            LOG.error("Cannot retire bot snapshot", error);
            return false;
        }
    }

    private boolean suspend(ServerBot bot, State state) {
        if (!managed(bot) || bot.suspendState != null) return false;
        bot.suspendState = state;
        try {
            return list.removeBot(bot, BotRemoveEvent.RemoveReason.INTERNAL, null, true, false);
        } finally {
            bot.suspendState = null;
        }
    }

    private boolean restore(Entry entry, BotRights rights) {
        if (entry.state() == State.ACTIVE || entry.state() == State.RESTORING || entry.state() == State.ARCHIVED) return false;
        if (!available() || !capacity(entry.owner(), rights) || cold.contains(entry.name())
            || list.getBotByName(entry.name()) != null || !entry.equals(store.get(entry.name()))
            || !locked.add(entry.name())) return false;
        try {
            CompoundTag data = store.read(entry);
            CompoundTag entity = data.getCompound("entity").orElseThrow();
            UUID world = new UUID(entity.getLong("WorldUUIDMost").orElseThrow(), entity.getLong("WorldUUIDLeast").orElseThrow());
            if (Bukkit.getWorld(world) == null || Bukkit.getPlayerExact(entry.name()) != null) return false;
            store.transition(data.copy(), State.RESTORING);
            ServerBot placed = list.restoreSnapshot(entry, entity);
            if (placed == null) {
                store.write(data);
                return false;
            }
            audit("RESTORE", entry.name(), entry.owner());
            return true;
        } catch (Exception error) {
            cold.add(entry.name());
            LOG.error("Restore failed for {}, check snapshot", entry.name(), error);
            return false;
        } finally {
            locked.remove(entry.name());
        }
    }

    void tick() {
        if (!enabled() || !LeavesConfig.modify.fakeplayer.enable || Bukkit.isStopping()) return;
        long now = System.currentTimeMillis();
        if (now < nextScan) return;
        nextScan = now + 1000;
        Set<UUID> owners = new LinkedHashSet<>();
        for (ServerBot bot : list.bots) if (managed(bot)) owners.add(bot.createPlayer);
        for (Entry entry : store.entries()) {
            boolean suspended = entry.state() == State.EXPIRED || entry.state() == State.OFFLINE;
            long days = config.getInt("suspension.retention-days");
            if (suspended && days > 0 && now - entry.since() >= TimeUnit.DAYS.toMillis(days)) {
                try {
                    store.transition(store.read(entry), State.ARCHIVED);
                    audit("ARCHIVE", entry.name(), entry.owner());
                } catch (Exception error) {
                    LOG.error("Cannot archive {}", entry.name(), error);
                }
            } else if (entry.state() == State.RESUME || (suspended && config.getBoolean("suspension.auto-restore"))) {
                owners.add(entry.owner());
            }
        }
        nextCheck.keySet().retainAll(owners);
        offline.retainAll(owners);
        offlineRights.keySet().retainAll(owners);
        deadlines.keySet().removeIf(id -> list.getBot(id) == null);
        int budget = 8;
        // Check the longest waiting owners first when the offline query budget is full.
        for (UUID id : owners.stream().sorted(Comparator.comparingLong(key -> nextCheck.getOrDefault(key, 0L))).toList()) {
            boolean online = Bukkit.getPlayer(id) != null;
            if (online) {
                if (offline.remove(id)) nextCheck.remove(id);
                offlineRights.remove(id);
            } else if (offline.add(id)) {
                nextCheck.remove(id);
            }
            if (now < nextCheck.getOrDefault(id, 0L) || !pending.add(id)) continue;
            if (!online && budget-- <= 0) {
                pending.remove(id);
                continue;
            }
            long interval = Math.max(1, config.getInt("expiration.check-interval-seconds")) * 1000L;
            nextCheck.put(id, now + (online ? Math.min(interval, 5000) : interval));
            BotRights.lookup(id, tiers, luckPerms).copy().orTimeout(15, TimeUnit.SECONDS)
                .whenComplete((result, failure) -> Bukkit.getScheduler().runTask(MinecraftInternalPlugin.INSTANCE, () -> {
                    pending.remove(id);
                    if (online != (Bukkit.getPlayer(id) != null)) {
                        nextCheck.remove(id);
                        return;
                    }
                    if (failure != null || !available()) {
                        LOG.warn("Cannot verify bot rights for {}, retrying", id, failure);
                        nextCheck.put(id, System.currentTimeMillis() + Math.max(1, config.getInt("failure-protection.retry-seconds")) * 1000L);
                        return;
                    }
                    if (online) {
                        reconcile(id, rights(Bukkit.getPlayer(id)), true);
                    } else {
                        offlineRights.put(id, result);
                        reconcile(id, result, false);
                    }
                }));
        }
    }

    private void reconcile(UUID owner, BotRights rights, boolean online) {
        long now = System.currentTimeMillis();
        boolean logout = !online && (!luckPerms || !rights.offline());
        int allowed = rights.exempt() ? Integer.MAX_VALUE : logout ? 0 : rights.limit();
        List<ServerBot> bots = active(owner).sorted(Comparator.comparingInt((ServerBot bot) -> bot.policyPriority)
            .reversed().thenComparingLong(bot -> bot.policyCreated)).toList();
        for (int i = 0; i < bots.size(); i++) {
            ServerBot bot = bots.get(i);
            if (i < allowed) {
                deadlines.remove(bot.getUUID());
                bot.policyPaused = false;
                continue;
            }
            long grace = 1000L * Math.max(0, config.getInt(logout ? "offline.logout-grace-seconds" : "expiration.grace-period-seconds"));
            long until = deadlines.computeIfAbsent(bot.getUUID(), key -> {
                if (online) Bukkit.getPlayer(owner).sendMessage(bot.getScoreboardName() + " 超出假人额度，将在 " + grace / 1000 + " 秒后暂存。");
                return now + grace;
            });
            nextCheck.merge(owner, until, Math::min);
            if (now >= until) {
                bot.policyPaused = true;
                if (suspend(bot, logout ? State.OFFLINE : State.EXPIRED)) {
                    deadlines.remove(bot.getUUID());
                } else {
                    deadlines.put(bot.getUUID(), now + Math.max(1, config.getInt("failure-protection.retry-seconds")) * 1000L);
                }
            }
        }
        for (Entry entry : store.entries().stream().filter(e -> e.owner().equals(owner))
            .sorted(Comparator.comparingInt(Entry::priority).reversed().thenComparingLong(Entry::created)).toList()) {
            if (cold.contains(entry.name())) continue;
            boolean suspended = entry.state() == State.EXPIRED || entry.state() == State.OFFLINE;
            if ((online || (luckPerms && rights.offline())) && (entry.state() == State.RESUME
                || (suspended && config.getBoolean("suspension.auto-restore")))) {
                restore(entry, rights);
            }
        }
    }

    public int command(CommandSender sender, String operation, String input, boolean management) {
        if (!enabled() || (management && !admin(sender))) return 0;
        if (management && config.getBoolean("audit.enabled")) LOG.info("[BotPolicy] admin={} operation={} arguments={}", sender.getName(), operation, input);
        try {
            String[] args = input.trim().split("\\s+");
            String name = args[0];
            Player self = sender instanceof Player player ? player : null;
            UUID viewer = self == null ? null : self.getUniqueId();
            if (management && operation.equals("reload")) {
                YamlConfiguration updated = new YamlConfiguration();
                updated.load(FILE);
                if (updated.contains("quota.global-limit") && updated.getInt("quota.global-limit") < 1) {
                    return fail(sender, "全服额度必须大于 0。");
                }
                for (String key : List.of("expiration.check-interval-seconds", "expiration.grace-period-seconds",
                    "offline.logout-grace-seconds", "suspension.retention-days", "suspension.auto-restore",
                    "ownership.allow-trust", "failure-protection.retry-seconds", "audit.enabled", "quota.global-limit")) {
                    if (updated.contains(key)) config.set(key, updated.get(key));
                }
                nextCheck.clear();
                sender.sendMessage("已重载策略参数。开关、权限来源和档位需重启。");
                return 1;
            }
            if (management && Set.of("inspect", "reconcile", "suspend", "restore").contains(operation)) {
                viewer = playerId(name);
                if (operation.equals("reconcile")) {
                    nextCheck.remove(viewer);
                    sender.sendMessage("已安排重新核对权限。");
                    return 1;
                }
                if (operation.equals("suspend") || operation.equals("restore")) {
                    int count = 0;
                    if (operation.equals("suspend")) {
                        for (ServerBot bot : active(viewer).toList()) if (suspend(bot, State.EXPIRED)) count++;
                    } else {
                        Player target = Bukkit.getPlayer(viewer);
                        if (target == null) return fail(sender, "请在主人在线时恢复。");
                        for (Entry entry : store.entries()) {
                            if (entry.owner().equals(viewer) && restore(entry, rights(target))) count++;
                        }
                    }
                    sender.sendMessage("已处理 " + count + " 个假人。");
                    return 1;
                }
            }
            if (Set.of("mine", "storage", "quota", "inspect", "list").contains(operation)) {
                boolean all = management && operation.equals("list");
                if (!all && viewer == null) return fail(sender, "请使用 /botadmin list");
                if (!all) {
                    Player target = Bukkit.getPlayer(viewer);
                    BotRights current = target == null ? offlineRights.get(viewer) : rights(target);
                    sender.sendMessage("运行 " + active(viewer).count() + "/" + (current == null ? "?" : current.limit())
                        + " 手动存储 " + stored(viewer) + "/" + (current == null ? "?" : current.storage())
                        + " 离线挂机 " + (current != null && current.offline() ? "允许" : "未授权或未知"));
                }
                for (ServerBot bot : list.bots) {
                    if (!operation.equals("storage") && (all || viewer.equals(bot.createPlayer))) {
                        sender.sendMessage(bot.getScoreboardName() + " 运行中 优先级 " + bot.policyPriority + " 主人 " + bot.createPlayer);
                    }
                }
                for (Entry entry : store.entries()) {
                    if ((all || entry.owner().equals(viewer)) && list.getBotByName(entry.name()) == null) {
                        sender.sendMessage(entry.name() + " " + entry.state() + " " + entry.owner());
                    }
                }
                if (all) sender.sendMessage("旧手动档 " + list.getManualSavedBotList().keySet() + " 旧常驻档 " + list.getResumeBotList().keySet());
                return 1;
            }
            ServerBot bot = list.getBotByName(name);
            Entry entry = store.get(name);
            if (management && operation.equals("recover")) {
                if (bot != null || entry == null || locked.contains(entry.name()) || (!cold.contains(entry.name()) && entry.state() != State.ARCHIVED)) return fail(sender, "请检查存档状态。");
                store.transition(store.read(entry), State.STORED);
                cold.remove(entry.name());
                audit("RECOVER by " + sender.getName(), name, entry.owner());
                sender.sendMessage("已转为手动暂存，请核对后恢复。");
                return 1;
            }
            if (operation.equals("restore") || operation.equals("load")) {
                if (entry == null && admin(sender)) {
                    ServerBot legacy = list.loadNewManualSavedBot(name);
                    if (legacy == null) legacy = list.loadNewResumeBot(name);
                    return legacy == null ? fail(sender, "旧档加载失败。") : 1;
                }
                if (entry == null || !entry.owner().equals(viewer) || self == null || entry.state() == State.ARCHIVED
                    || !sender.hasPermission("leaves.bot.restore") || !restore(entry, rights(self))) {
                    return fail(sender, "无法恢复，请核对权限、额度、世界和存档状态。");
                }
                sender.sendMessage("已恢复 " + name);
                return 1;
            }
            if (management && operation.equals("owner") && entry != null) {
                sender.sendMessage(entry.owner().toString());
                return 1;
            }
            if (bot == null || bot.suspendState != null || !access(sender, bot, false)) return fail(sender, "找不到可管理的假人。");
            switch (operation) {
                case "owner", "info", "trustlist" -> {
                    sender.sendMessage(name + " 主人 " + bot.createPlayer + " 优先级 " + bot.policyPriority + " 信任 " + bot.trusted);
                    return 1;
                }
                case "suspend", "save" -> {
                    if (self == null || !self.getUniqueId().equals(bot.createPlayer) || !available()
                        || stored(bot.createPlayer) >= rights(self).storage() || !suspend(bot, State.STORED)) {
                        return fail(sender, "暂存失败，请检查存储额度和服务器日志。");
                    }
                    sender.sendMessage("已暂存 " + name);
                    return 1;
                }
            }
            if (args.length != 2) return fail(sender, "请输入假人名以及目标玩家或优先级。");
            UUID previous = bot.createPlayer;
            int priority = bot.policyPriority;
            Set<UUID> trusted = Set.copyOf(bot.trusted);
            switch (operation) {
                case "priority" -> bot.policyPriority = Integer.parseInt(args[1]);
                case "trust", "untrust" -> {
                    if (!config.getBoolean("ownership.allow-trust")) return fail(sender, "信任功能未启用。");
                    UUID target = playerId(args[1]);
                    if (operation.equals("trust")) bot.trusted.add(target);
                    else bot.trusted.remove(target);
                }
                case "transfer" -> {
                    if (!management || !available()) return 0;
                    Player target = Bukkit.getPlayer(playerId(args[1]));
                    if (target == null || active(target.getUniqueId()).count() >= rights(target).limit()) return fail(sender, "目标离线或额度不足。");
                    if (!managed(bot) && !list.retireLegacy(bot)) return fail(sender, "旧档索引未能安全移除。");
                    bot.createPlayer = target.getUniqueId();
                    bot.trusted.clear();
                }
                default -> { return 0; }
            }
            if (!managed(bot) || !checkpoint(bot, State.ACTIVE)) {
                bot.createPlayer = previous;
                bot.policyPriority = priority;
                bot.trusted.clear();
                bot.trusted.addAll(trusted);
                return fail(sender, "写入失败，旧档需先由管理员分配主人。");
            }
            if (operation.equals("transfer")) {
                deadlines.remove(bot.getUUID());
                bot.policyPaused = false;
                if (bot.removeTaskId != -1) {
                    Bukkit.getScheduler().cancelTask(bot.removeTaskId);
                    bot.removeTaskId = -1;
                }
                bot.closeBotViewers();
            }
            audit(operation + " by " + sender.getName() + " " + args[1], name, bot.createPlayer);
            sender.sendMessage("已更新 " + name);
            return 1;
        } catch (Exception error) {
            if (!(error instanceof IllegalArgumentException)) LOG.error("Bot policy command failed", error);
            return fail(sender, "操作失败，请检查参数。玩家可用在线名称或 UUID。");
        }
    }

    private static UUID playerId(String name) {
        Player player = Bukkit.getPlayerExact(name);
        return player != null ? player.getUniqueId() : UUID.fromString(name);
    }

    private static int fail(CommandSender sender, String message) {
        sender.sendMessage(message);
        return 0;
    }
}
