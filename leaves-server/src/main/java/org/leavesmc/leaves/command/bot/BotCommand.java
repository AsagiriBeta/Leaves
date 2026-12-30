package org.leavesmc.leaves.command.bot;

import com.mojang.brigadier.builder.ArgumentBuilder;
import com.mojang.brigadier.arguments.StringArgumentType;
import io.papermc.paper.command.brigadier.Commands;
import org.leavesmc.leaves.bot.BotList;
import org.leavesmc.leaves.bot.BotPolicy;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import org.bukkit.command.CommandSender;
import org.jetbrains.annotations.NotNull;
import org.leavesmc.leaves.command.RootNode;
import org.leavesmc.leaves.command.bot.subcommands.ActionCommand;
import org.leavesmc.leaves.command.bot.subcommands.ConfigCommand;
import org.leavesmc.leaves.command.bot.subcommands.CreateCommand;
import org.leavesmc.leaves.command.bot.subcommands.ListCommand;
import org.leavesmc.leaves.command.bot.subcommands.LoadCommand;
import org.leavesmc.leaves.command.bot.subcommands.RemoveCommand;
import org.leavesmc.leaves.command.bot.subcommands.SaveCommand;

import static org.leavesmc.leaves.command.CommandUtils.registerPermissions;

public class BotCommand extends RootNode {
    public static final BotCommand INSTANCE = new BotCommand();
    private static final String PERM_BASE = "bukkit.command.bot";

    private BotCommand() {
        super("bot", PERM_BASE);
        this.children(
            ListCommand::new,
            ConfigCommand::new,
            RemoveCommand::new,
            LoadCommand::new,
            SaveCommand::new,
            ActionCommand::new,
            CreateCommand::new
        );
    }

    @Override
    protected ArgumentBuilder<CommandSourceStack, ?> compile() {
        registerPermissions(PERM_BASE, this.children);
        var root = super.compile();
        if (enabled()) {
            for (String operation : java.util.List.of("mine", "quota", "storage", "info", "priority", "trust", "untrust", "trustlist", "suspend", "restore")) {
                addOperation(root, operation, false);
            }
        }
        return root;
    }

    private static boolean enabled() {
        return BotList.INSTANCE != null && BotList.INSTANCE.policy.enabled();
    }

    private static void addOperation(ArgumentBuilder<CommandSourceStack, ?> root, String operation, boolean admin) {
        var node = Commands.literal(operation);
        node.executes(ctx -> BotList.INSTANCE.policy.command(ctx.getSource().getSender(), operation, "", admin));
        node.then(Commands.argument("arguments", StringArgumentType.greedyString()).executes(ctx ->
            BotList.INSTANCE.policy.command(ctx.getSource().getSender(), operation, StringArgumentType.getString(ctx, "arguments"), admin)));
        root.then(node);
    }

    private static final RootNode ADMIN = new RootNode("botadmin", "leaves.bot.admin") {
        @Override
        public boolean requires(CommandSourceStack source) {
            return enabled() && BotPolicy.admin(source.getSender());
        }

        @Override
        protected ArgumentBuilder<CommandSourceStack, ?> compile() {
            var root = super.compile();
            for (String operation : java.util.List.of("inspect", "list", "owner", "transfer", "suspend", "restore", "reconcile", "recover", "reload")) {
                addOperation(root, operation, true);
            }
            return root;
        }
    };

    @Override
    public boolean requires(CommandSourceStack source) {
        return enabled() || super.requires(source);
    }

    @Override
    public void register() {
        super.register();
        if (enabled()) ADMIN.register();
    }

    @Override
    public void unregister() {
        if (enabled()) ADMIN.unregister();
        super.unregister();
    }

    public static boolean hasPermission(@NotNull CommandSender sender) {
        return sender.hasPermission(PERM_BASE);
    }

    public static boolean hasPermission(@NotNull CommandSender sender, String subcommand) {
        return sender.hasPermission(PERM_BASE) || sender.hasPermission(PERM_BASE + "." + subcommand);
    }
}
