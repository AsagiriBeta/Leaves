# Bukkit 插件加载顺序兼容选项（实验性）

默认保留 Paper 原有行为。需要在隔离副本中验证时，在 Java 的 -jar 参数前加上 `-Dleaves.resolveBukkitLoadHints=true`。插件仍放在 plugins 目录，保留现有配置和依赖库。

只有正常排序失败时才尝试处理。若有且只有一条 Bukkit 插件的 loadbefore 顺序要求，忽略它就能让整个加载图无环，才会在该次启动忽略这条要求，并记录插件名称。该逻辑跳过包含 Paper 原生插件或别名的环，也不移除与同方向 depend、softdepend 重合的边。找不到唯一候选时继续使用 Paper 原有处理逻辑。不会修改插件 JAR。

例如 eco 要求先于 CMI 加载，同时存在经 ItemsAdder、Skript 和 Residence 返回 CMI 的依赖链。忽略这一条要求可能影响插件间的挂钩时机。请检查经济、领地、附魔、物品和脚本的实际交互，仅启动成功不能验证它们。优先请插件作者调整声明。移除该 JVM 参数并重启即可恢复默认算法。

参考 [Paper 文档](https://docs.papermc.io/paper/dev/getting-started/paper-plugins/) 和 [PaperMC/Paper #13584](https://github.com/PaperMC/Paper/issues/13584)。本选项是此分叉的实验方案。
