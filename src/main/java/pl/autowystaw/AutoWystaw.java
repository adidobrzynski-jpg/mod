package pl.autowystaw;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.minecraft.client.MinecraftClient;
import net.minecraft.text.Text;

import static net.fabricmc.fabric.api.client.command.v2.ClientCommandManager.argument;
import static net.fabricmc.fabric.api.client.command.v2.ClientCommandManager.literal;

public class AutoWystaw implements ClientModInitializer {
    private boolean active = false;
    private int interval, timer, amount, price;

    @Override
    public void onInitializeClient() {
        ClientCommandRegistrationCallback.EVENT.register((dispatcher, access) -> dispatcher.register(
            literal("autowystaw")
                .then(literal("stop").executes(ctx -> {
                    active = false;
                    ctx.getSource().sendFeedback(Text.literal("AutoWystaw: wyłączony"));
                    return 1;
                }))
                .then(argument("sekundy", IntegerArgumentType.integer(30, 86400))
                    .then(argument("liczba", IntegerArgumentType.integer(1))
                        .then(argument("cena", IntegerArgumentType.integer(1)).executes(ctx -> {
                            interval = IntegerArgumentType.getInteger(ctx, "sekundy") * 20;
                            amount = IntegerArgumentType.getInteger(ctx, "liczba");
                            price = IntegerArgumentType.getInteger(ctx, "cena");
                            timer = interval;
                            active = true;
                            ctx.getSource().sendFeedback(Text.literal(
                                "AutoWystaw: włączony. Trzymaj przedmiot w ręce."));
                            return 1;
                        }))))));

        ClientTickEvents.END_CLIENT_TICK.register(this::tick);
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> active = false);
    }

    private void tick(MinecraftClient client) {
        if (!active || client.player == null || --timer > 0) return;
        timer = interval;
        // Pusta ręka = wyłącz, żeby nie spamować serwera
        if (client.player.getMainHandStack().isEmpty()) {
            active = false;
            client.player.sendMessage(Text.literal("AutoWystaw: pusta ręka, wyłączam"), false);
            return;
        }
        client.player.networkHandler.sendChatCommand("wystaw " + amount + " " + price);
    }
}
