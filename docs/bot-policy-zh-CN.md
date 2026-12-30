# Leaves 26.2 社群假人使用手册

适用 AsagiriBeta/Leaves 的假人策略版。服务端使用 Java 25。默认关闭联动，普通 Leaves 用户可以继续使用原来的假人指令。

## 上线前

1. 正常停服。备份主世界及其所有维度、假人数据、配置和权限库。测试服使用独立的权限库，避免测试授权影响正式玩家。
2. 将发布的 Leavesclip JAR 放入服务端目录，安装适配 26.2 的 LuckPerms Bukkit。首次执行 `java -Xms2G -Xmx4G -jar leaves.jar --nogui`，按实际文件名调整。首次启动需要下载原版服务端。
3. 保持 `leaves.yml` 中 `settings.modify.fakeplayer.enable` 开启。首次启动会生成 `config/leaves-bot-policy.yml`。先在 LuckPerms 配好额度，再停服把策略的 `enabled` 改成 `true`，重启。
4. 用非 OP 测试账号执行 `/bot quota`。管理员执行 `/botadmin list` 检查旧档。确认在线、离线、到期、续费的结果再对全服开放。

## 示例配置

```yaml
enabled: true
permissions:
  provider: luckperms
quota:
  global-limit: 50
  allowed-limits: [1, 2, 3, 5, 8, 10, 20, 30]
expiration:
  check-interval-seconds: 60
  grace-period-seconds: 600
offline:
  logout-grace-seconds: 300
suspension:
  retention-days: 30
  auto-restore: false
ownership:
  allow-trust: true
failure-protection:
  retry-seconds: 30
audit:
  enabled: true
```

| 配置 | 含义 |
| --- | --- |
| permissions.provider | 推荐 luckperms。在线沿用 Bukkit 权限，离线通过 LuckPerms API 异步读最终权限。bukkit 模式无需 LP，离线一律按下线宽限期暂存 |
| quota.global-limit | 全服共用。与 leaves.yml 的 settings.modify.fakeplayer.limit 取较小值，原版默认 10。要允许 50 个需同时调高两处 |
| quota.allowed-limits | 支持的正整数档位，运行与存储共用。增加 12 档需要在此加入 12 并授权相应节点 |
| expiration.check-interval-seconds | 在线每次复核间隔最多 5 秒，离线按此配置分批查，每秒最多发起 8 个离线查询。大服和低 TPS 时会有延迟 |
| expiration.grace-period-seconds | 确认超额后开始计时。宽限期中已有假人继续运行，恢复额度后取消回收。0 表示复核发现超额即回收 |
| offline.logout-grace-seconds | 无离线权限时使用。离线仍有挂机权限且额度下降时用超额宽限期 |
| suspension.retention-days | 到期、下线暂存保留天数。0 表示长期保留。到期转归档，保留文件供管理员核实 |
| suspension.auto-restore | 默认手动恢复。开启后有余额时可自动恢复到期、下线暂存的假人。玩家主动暂存的假人仍需手动恢复 |
| ownership.allow-trust | 允许假人主人给其他玩家授予动作控制权 |
| failure-protection.retry-seconds | 权限查询失败或回收写盘失败后的重试间隔。权限未知时保留已有假人。使用 luckperms 且插件未启用时拒绝玩家新建和恢复 |
| audit.enabled | 在服务器日志写入带 [BotPolicy] 的操作记录，按服务器日志轮转策略保留 |

`/botadmin reload` 可重读全服上限、复核及宽限时间、暂存、信任、重试和日志开关。策略开关、权限来源、档位需要重启。已开始的宽限计时不会因重载重新开始。

## 权限与授权

| 权限 | 作用 |
| --- | --- |
| bukkit.command.bot.create | 允许执行原有创建指令，同时需要运行额度 |
| bukkit.command.bot.action | 操作本人或被信任假人的动作，需开启 use-action |
| bukkit.command.bot.list | 原版全服假人列表 |
| bukkit.command.bot.config | 按原配置开放修改自己假人的行为 |
| bukkit.command.bot.remove | 移除并按原版规则掉落物品。只想让玩家收回时可省略 |
| bukkit.command.bot.save / load | 原有手动命令，依赖 manual-save-and-load。新策略另有 suspend / restore |
| leaves.bot.limit.N / leaves.bot.storage.N | 同时运行数和主动暂存数。各自取最高授权档，默认 0。N 可用 unlimited，仍受全服上限约束 |
| leaves.bot.restore | 玩家手动恢复自己的暂存假人，仍需运行额度 |
| leaves.bot.offline | 主人离线后允许假人继续工作，仍需运行额度 |
| leaves.bot.manage.others | 跨主人管理，原版子命令仍需相应权限 |
| leaves.bot.bypass.expiration | 豁免运行中自动回收，仅供运维 |
| leaves.bot.admin | 管理员命令和跨主人操作。只授给可信管理员 |

避免把 `bukkit.command.bot` 整体授给会员。该父节点会通过全部原版子命令检查。建议使用全服或服务器级权限，离线用户没有在线时的世界上下文。OP 账号可能默认通过额外的权限检查。

### VIP 一台，SVIP 三台

```mcfunction
/lp creategroup vip
/lp group vip permission set bukkit.command.bot.create true
/lp group vip permission set bukkit.command.bot.action true
/lp group vip permission set leaves.bot.limit.1 true
/lp group vip permission set leaves.bot.storage.3 true
/lp group vip permission set leaves.bot.offline true
/lp group vip permission set leaves.bot.restore true
/lp creategroup svip
/lp group svip parent add vip
/lp group svip permission set leaves.bot.limit.3 true
/lp group svip permission set leaves.bot.storage.10 true
/lp user Steve parent addtemp svip 30d accumulate
```

已有组可以跳过创建。续费重复最后一条，控制台去掉开头斜杠。商城管理订单、退款、期限和到期预告。核心只看有效权限，任何其他来源授予的额度也生效。用 `/lp user Steve permission check leaves.bot.limit.3` 排查继承，用 `/lp user Steve parent info` 核对期限。

## 玩家操作

```mcfunction
/bot quota
/bot create IronFarm
/bot mine
/bot info IronFarm
/bot priority IronFarm 100
/bot trust IronFarm Alex
/bot trustlist IronFarm
/bot untrust IronFarm Alex
/bot suspend IronFarm
/bot storage
/bot restore IronFarm
```

用假人完整名称，包含配置的前后缀。目标玩家支持在线名称或 UUID。信任仅授权动作，被信任者也需要 action 权限。主人 UUID 跨改名保留。普通玩家不能移除、保存、修改或打开他人假人背包。背包交互仍受原版 open-fakeplayer-inventory 开关控制。

各世界合计运行额度。创建皮肤异步下载完成后，在服务器线程最终放置时确定名额，先完成者先占用。降级优先保留数值高者，同优先级保留创建较早者。会员从 3 台降到 1 台时，其余两台宽限后暂存。自动回收不消耗主动存储额度。暂存后假人离开世界，停止动作。恢复需要原世界可用、名称空闲以及个人和全服额度。

```mermaid
flowchart TD
    A[复核有效权限] --> B{是否超额或无离线资格}
    B -->|否| C[继续运行]
    B -->|是| D[宽限期]
    D -->|恢复额度| C
    D -->|仍超额| E[停止动作并关闭背包]
    E --> F{快照写入成功}
    F -->|失败| G[保留实体并重试]
    G --> E
    F -->|成功| H[暂存并移出世界]
    H --> I{恢复时复核权限和世界}
    I -->|通过| J[锁定快照并恢复一次]
    I -->|未通过| H
    J --> C
```

## 管理员与旧档迁移

| 命令 | 功能 |
| --- | --- |
| /botadmin list | 列出活跃假人、策略档和旧手动、常驻索引 |
| /botadmin inspect Steve | 查看主人的运行和存储情况。离线玩家使用 UUID，未缓存的权限显示问号 |
| /botadmin owner IronFarm | 核对归属 |
| /botadmin transfer IronFarm Steve | 将在线假人交给在线且仍有额度的玩家，清空原信任名单 |
| /botadmin suspend Steve | 批量按回收方式暂存。启用自动恢复后，有额度会重新放出 |
| /botadmin restore Steve | 恢复玩家可用存档，仍受额度、世界和名称限制 |
| /botadmin reconcile Steve | 请求下次扫描复核权限 |
| /botadmin recover IronFarm | 将已核对的异常停机快照或归档转成手动存储 |
| /botadmin reload | 重载动态配置 |

旧版的 `fakeplayer.dat`、`fakeplayerdata/`、`resume_fakeplayer.dat`、`resume_fakeplayerdata/` 仍按原格式读取。原版旧档没有可靠的创建者 UUID，默认只允许管理人员操作。控制台和未提供玩家创建者的插件创建的假人也按公共假人处理。

1. 停服备份后开启策略。先执行 `botadmin list`。旧常驻档可以沿用原来的 resident-fakeplayer 加载机制。
2. 对旧手动档或未上线的旧常驻档，控制台执行 `bot restore IronFarm`。原世界必须已加载。旧档同时存在同名手动和常驻记录时，先停服核查并备份两份。
3. 让归属玩家上线并确认剩余额度。执行 `botadmin transfer IronFarm Steve`，再用 `botadmin owner IronFarm` 核实 UUID。
4. 正常停服重启，核对背包和动作。策略管理的假人保存在主世界目录的 `leaves-bots/<假人 UUID>.dat`，与旧目录一并备份。切换正版验证、代理转发或 UUID 生成规则前务必核对身份映射。

### 存档和故障处理

| 状态 | 处理 |
| --- | --- |
| ACTIVE | 运行中定期写入的检查点。重启发现遗留检查点时先隔离 |
| RESUME | 正常关服保存，启动后权限和目标世界满足时恢复 |
| STORED | 玩家主动收回，等待手动恢复 |
| EXPIRED / OFFLINE | 超额 / 下线收回，符合条件时可恢复 |
| ARCHIVED | 超过保留天数，需管理员核实 |
| RESTORING | 正在恢复。异常中断后需管理员复核 |

每个策略假人以一个压缩 NBT 文件保存身份、权限归属、优先级和实体数据。恢复前先写入 RESTORING，加载成功后切换为 ACTIVE。主线程重新检查容量并防止同一快照被同时消费。暂存时先关闭背包，写入成功后移出世界。写盘失败时检查磁盘空间、权限和 [BotPolicy] 日志。自动回收失败会暂停动作并重试。

强制结束进程、机器掉电或单独回滚某个世界后，世界容器与假人背包可能处于不同保存时刻。检查最后一次存档、容器、掉落物和转移记录。确认不会重复发放物品后，执行 `botadmin recover IronFarm`，再由主人执行 `/bot restore IronFarm`。无法确认时使用同一时点的全套备份。不要在运行时替换快照或同时导入旧副本。

关闭策略或回退版本前，先停服并备份全部目录。旧核心不能直接读取策略快照。回退测试应还原升级前配套的世界与玩家档。

## CoreProtect 与实服验收

开启策略时，假人普通挖掘走 Paper 的方块破坏流程，插件可以取消破坏，CoreProtect 按假人名记账。可执行 `/co lookup u:IronFarm t:10m` 对照动作时间和坐标。假人的所有者变更要结合 [BotPolicy] 日志核对。原版 Leaves 对假人部分 PlayerEvent 的过滤仍然生效，不能假定所有交互都像真人一样记录。

建议在测试世界用以下步骤验收。

1. 两个普通账号分别授权 create 和 action，只给 A 一台额度。A 连续创建两次，核对全服只增加一个假人。
2. B 尝试操作 A 的假人，应被拒绝。A 执行 trust 后 B 可以控制动作，仍不能拿走或转移假人。
3. 给假人放入可计数物品，记录背包、坐标和世界。使用短期限临时组，移除其它额度来源。主人离线后等到临时组过期并经过复核与宽限，检查 /botadmin list。
4. 续费并执行两次 restore。核对只出现一个实体，物品数量相同。正常 stop 后再启动，检查归属及优先级。
5. 在封闭的测试场地让假人面朝目标，装备剑，执行 `/bot action IronFarm start attack 0 14 -1`。观察服务端日志及 CoreProtect 击杀记录，完成后执行 `/bot action IronFarm stop all`。真实刷怪塔请按正式服的附魔、怪物种类、插件版本和难度复测。
6. 如果出现异常，保留 `logs/latest.log` 中第一条异常及完整 Caused by、对应 `crash-reports`、插件清单、假人动作参数、武器附魔和目标怪物。区分整个 Java 进程退出、插件事件报错、计时器超时以及单个动作停止。

本模块不查询订单、主权限组或剩余付费时长。采用在线 Bukkit 检查和离线 LuckPerms 查询，按周期复核。提前续费通知应由掌握准确到期时间的服务发送。
