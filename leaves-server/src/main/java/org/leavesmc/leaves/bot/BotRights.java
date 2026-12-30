package org.leavesmc.leaves.bot;

import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;

import java.lang.reflect.Method;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.Predicate;

record BotRights(int limit, int storage, boolean offline, boolean exempt) {
    static BotRights resolve(List<Integer> tiers, Predicate<String> check) {
        int limit = maximum(tiers, "leaves.bot.limit.", check);
        int storage = maximum(tiers, "leaves.bot.storage.", check);
        return new BotRights(limit, storage, check.test("leaves.bot.offline"), check.test("leaves.bot.bypass.expiration"));
    }

    private static int maximum(List<Integer> tiers, String prefix, Predicate<String> check) {
        if (check.test(prefix + "unlimited")) return Integer.MAX_VALUE;
        return tiers.stream().filter(n -> check.test(prefix + n)).mapToInt(Integer::intValue).max().orElse(0);
    }

    // LuckPerms is loaded by a plugin class loader. Resolve only its public API, never plugin internals.
    static CompletableFuture<BotRights> lookup(UUID id, List<Integer> tiers, boolean useLuckPerms) {
        Player online = Bukkit.getPlayer(id);
        Plugin plugin = Bukkit.getPluginManager().getPlugin("LuckPerms");
        if (useLuckPerms && (plugin == null || !plugin.isEnabled())) {
            return CompletableFuture.failedFuture(new IllegalStateException("LuckPerms unavailable"));
        }
        if (online != null) return CompletableFuture.completedFuture(resolve(tiers, online::hasPermission));
        if (!useLuckPerms) return CompletableFuture.completedFuture(new BotRights(0, 0, false, false));
        try {
            ClassLoader loader = plugin.getClass().getClassLoader();
            Class<?> api = loader.loadClass("net.luckperms.api.LuckPerms");
            Object service = Bukkit.getServicesManager().load(api);
            Object manager = api.getMethod("getUserManager").invoke(service);
            Method load = loader.loadClass("net.luckperms.api.model.user.UserManager").getMethod("loadUser", UUID.class);
            Method cached = loader.loadClass("net.luckperms.api.model.PermissionHolder").getMethod("getCachedData");
            Method permissions = loader.loadClass("net.luckperms.api.cacheddata.CachedDataManager").getMethod("getPermissionData");
            Method check = loader.loadClass("net.luckperms.api.cacheddata.CachedPermissionData").getMethod("checkPermission", String.class);
            CompletableFuture<?> future = (CompletableFuture<?>) load.invoke(manager, id);
            return future.thenApply(user -> {
                try {
                    Object data = permissions.invoke(cached.invoke(user));
                    return resolve(tiers, node -> {
                        try {
                            return ((Enum<?>) check.invoke(data, node)).name().equals("TRUE");
                        } catch (ReflectiveOperationException exception) {
                            throw new IllegalStateException(exception);
                        }
                    });
                } catch (ReflectiveOperationException exception) {
                    throw new IllegalStateException(exception);
                }
            });
        } catch (ReflectiveOperationException | RuntimeException exception) {
            return CompletableFuture.failedFuture(exception);
        }
    }
}
