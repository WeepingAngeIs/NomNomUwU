package dev.anya.nomnomuwu;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.DoubleArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.exceptions.DynamicCommandExceptionType;
import java.util.Collection;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

/** All authority checks occur on the server; ordinary players can only change their own opt-out. */
public final class NomCommands {
    private static final DynamicCommandExceptionType INVALID =
        new DynamicCommandExceptionType(message -> Component.literal(String.valueOf(message)));

    private NomCommands() {}

    public static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        dispatcher.register(Commands.literal("nom")
            .executes(context -> open(context.getSource(), "journal"))
            .then(Commands.literal("journal")
                .executes(context -> open(context.getSource(), "journal")))
            .then(Commands.literal("settings")
                .requires(source -> source.hasPermission(2))
                .executes(context -> open(context.getSource(), "settings")))
            .then(Commands.literal("allowfeeding")
                .then(Commands.literal("on").executes(context -> allowFeeding(context.getSource(), true)))
                .then(Commands.literal("off").executes(context -> allowFeeding(context.getSource(), false))))
            .then(Commands.literal("progress")
                .requires(source -> source.hasPermission(2))
                .then(Commands.literal("set")
                    .then(Commands.argument("targets", EntityArgument.players())
                        .then(Commands.argument("percent", IntegerArgumentType.integer(0, 100))
                            .executes(context -> progress(context, false)))))
                .then(Commands.literal("add")
                    .then(Commands.argument("targets", EntityArgument.players())
                        .then(Commands.argument("percent", IntegerArgumentType.integer(-100, 100))
                            .executes(context -> progress(context, true))))))
            .then(Commands.literal("hearts")
                .requires(source -> source.hasPermission(2))
                .then(Commands.literal("add")
                    .then(Commands.argument("targets", EntityArgument.players())
                        .then(Commands.argument("amount", DoubleArgumentType.doubleArg(Double.MIN_VALUE))
                            .executes(NomCommands::hearts))))));
    }

    private static int open(CommandSourceStack source, String view) throws CommandSyntaxException {
        ServerPlayer player = source.getPlayerOrException();
        NomNetwork.sendSnapshot(player, view);
        return 1;
    }

    private static int allowFeeding(CommandSourceStack source, boolean allow) throws CommandSyntaxException {
        ServerPlayer player = source.getPlayerOrException();
        NomProgress.setAllowFeeding(player, allow);
        source.sendSuccess(() -> Component.literal(allow
            ? "NomNomUwU: other players can feed you and share meals with you."
            : "NomNomUwU: feeding and shared meals from other players are now blocked."), false);
        return 1;
    }

    private static int progress(CommandContext<CommandSourceStack> context, boolean add)
        throws CommandSyntaxException {
        Collection<ServerPlayer> targets = EntityArgument.getPlayers(context, "targets");
        int percent = IntegerArgumentType.getInteger(context, "percent");
        try {
            for (ServerPlayer player : targets) {
                if (add) NomProgress.addProgressPercent(player, percent);
                else NomProgress.setProgressPercent(player, percent);
            }
        } catch (IllegalArgumentException ex) {
            throw INVALID.create(ex.getMessage());
        }
        context.getSource().sendSuccess(() -> Component.literal("NomNomUwU: "
            + (add ? "adjusted progress by " + percent + " percentage points" : "set progress to " + percent + "%")
            + " for " + targets.size() + " player(s). Tasted-food history and earned hearts are preserved."), true);
        return targets.size();
    }

    private static int hearts(CommandContext<CommandSourceStack> context) throws CommandSyntaxException {
        Collection<ServerPlayer> targets = EntityArgument.getPlayers(context, "targets");
        double amount = DoubleArgumentType.getDouble(context, "amount");
        // Preflight the full selection so an overflowing total cannot partially apply a batch.
        for (ServerPlayer player : targets) {
            double total = NomData.get(player.server).player(player.getUUID()).bonusHearts() + amount;
            if (!Double.isFinite(total * 2)) throw INVALID.create("Heart total is too large for " + player.getScoreboardName());
        }
        try {
            for (ServerPlayer player : targets) NomProgress.addPermanentHearts(player, amount);
        } catch (IllegalArgumentException ex) {
            throw INVALID.create(ex.getMessage());
        }
        context.getSource().sendSuccess(() -> Component.literal("NomNomUwU: added " + amount
            + " permanent hearts to " + targets.size() + " player(s)."), true);
        return targets.size();
    }
}
