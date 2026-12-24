package pl.autowystaw;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.ingame.HandledScreen;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.component.type.LoreComponent;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.registry.Registries;
import net.minecraft.screen.slot.Slot;
import net.minecraft.screen.slot.SlotActionType;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.text.Style;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;

import java.util.Optional;
import java.util.Random;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static net.fabricmc.fabric.api.client.command.v2.ClientCommandManager.argument;
import static net.fabricmc.fabric.api.client.command.v2.ClientCommandManager.literal;

public class AutoWystaw implements ClientModInitializer {
    private boolean active = false;
    private boolean openGui = false;
    private int timer;
    private int seconds = 60, amount = 1, price = 500;

    // Skan rynku
    private static final Pattern EXPIRES =
        Pattern.compile("nie za\\s*(?:(\\d+)h)?\\s*(?:(\\d+)m)?\\s*(?:(\\d+)s)?");
    private final String marketCommand = "rynek";
    private int scanMinutes = 0;   // 0 = skan wyłączony
    private int scanTimer, step, stepWait, timeout;

    // Skan ceny przed wystawieniem
    private static final Pattern COST =
        Pattern.compile("Koszt\\s*\\$\\s*([0-9][0-9.,]*)\\s*([kKmM]?)");
    private boolean priceScan = true;
    private int minPrice = 100;
    private int lastMinutes = 10;
    private String itemName = "";   // wystawiany przedmiot, puste = to, co w ręce
    private Item lastItem;
    private int listedCount = 0;      // ile razy wysłano /wystaw
    private long listedValue = 0;     // suma cen z tych wystawień
    private boolean statsTab = false;
    private String search = "";   // puste = nazwa przedmiotu z ręki

    // Motywy: nazwa, tło, ramka i tytuł, tekst, włączone, wyłączone
    private static final String[] THEME_NAMES = {"Ciemny", "Jasny", "Fioletowy"};
    private static final int[][] THEMES = {
        {0xF0101018, 0xFF55FF55, 0xFFFFFFFF, 0xFF55FF55, 0xFFFF5555},
        {0xF0F2F2F2, 0xFF1A4DB3, 0xFF202020, 0xFF107A10, 0xFFB00020},
        {0xF02A0E45, 0xFFC77DFF, 0xFFF1E0FF, 0xFF7CFF9B, 0xFFFF7A9C}
    };
    private int theme = 0;
    private int priceStep, priceWait, priceTimeout, sortClicks;
    private Item scanned;

    @Override
    public void onInitializeClient() {
        ClientCommandRegistrationCallback.EVENT.register((dispatcher, access) -> dispatcher.register(
            literal("autowystaw")
                .executes(ctx -> help(ctx.getSource()))
                .then(literal("pomoc").executes(ctx -> help(ctx.getSource())))
                .then(literal("start").executes(ctx -> {
                    start(seconds, amount, price);
                    ctx.getSource().sendFeedback(say("§awłączony. " + info()));
                    return 1;
                }))
                .then(literal("status").executes(ctx -> {
                    ctx.getSource().sendFeedback(say(
                        (active ? "§aWłączony. " : "§cWyłączony. ") + info()));
                    return 1;
                }))
                .then(literal("gui").executes(ctx -> {
                    openGui = true; // otworzymy po zamknięciu czatu
                    return 1;
                }))
                .then(literal("skan")
                    .then(literal("stop").executes(ctx -> {
                        scanMinutes = 0;
                        step = 0;
                        ctx.getSource().sendFeedback(say("§cSkan rynku wyłączony"));
                        return 1;
                    }))
                    .then(argument("minuty", IntegerArgumentType.integer(1, 1400)).executes(ctx -> {
                        scanMinutes = IntegerArgumentType.getInteger(ctx, "minuty");
                        lastMinutes = scanMinutes;
                        scanTimer = scanMinutes * 1200;
                        ctx.getSource().sendFeedback(say(
                            "§aSkan co " + scanMinutes + " min, zdejmuje oferty starsze niż tyle"));
                        return 1;
                    })))
                .then(literal("min")
                    .then(argument("cena", IntegerArgumentType.integer(1)).executes(ctx -> {
                        minPrice = IntegerArgumentType.getInteger(ctx, "cena");
                        ctx.getSource().sendFeedback(say("§aCena minimalna: " + minPrice));
                        return 1;
                    })))
                .then(literal("stop").executes(ctx -> {
                    active = false;
                    scanMinutes = 0;
                    step = 0;
                    ctx.getSource().sendFeedback(say("wyłączony"));
                    ctx.getSource().sendFeedback(say(summary()));
                    return 1;
                }))
                .then(argument("sekundy", IntegerArgumentType.integer(5, 86400))
                    .then(argument("liczba", IntegerArgumentType.integer(1))
                        .then(argument("cena", IntegerArgumentType.integer(1)).executes(ctx -> {
                            start(IntegerArgumentType.getInteger(ctx, "sekundy"),
                                  IntegerArgumentType.getInteger(ctx, "liczba"),
                                  IntegerArgumentType.getInteger(ctx, "cena"));
                            ctx.getSource().sendFeedback(say(
                                "§awłączony. Trzymaj przedmiot w ręce."));
                            return 1;
                        }))))));

        ClientTickEvents.END_CLIENT_TICK.register(this::tick);
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> {
            active = false;
            scanMinutes = 0;
            step = 0;
        });
    }

    private String info() {
        return "Co " + seconds + " s, liczba " + amount + ", cena " + price + ", minimum " + minPrice;
    }

    private static final Formatting[] COLORS = {
        Formatting.RED, Formatting.GOLD, Formatting.YELLOW, Formatting.GREEN,
        Formatting.AQUA, Formatting.BLUE, Formatting.LIGHT_PURPLE
    };
    private final Random random = new Random();

    // Wspólny wygląd wiadomości moda
    private static Text say(String text) {
        return Text.literal("§6§l[AutoWystaw] §r" + text);
    }

    // Pasuje nazwa z gry albo angielskie id (np. anvil)
    private boolean matches(ItemStack stack) {
        String wanted = itemName.toLowerCase().replace(' ', '_');
        if (wanted.equals("kowadło") || wanted.equals("kowadlo")) wanted = "anvil";
        return Registries.ITEM.getId(stack.getItem()).getPath().equals(wanted)
            || stack.getName().getString().equalsIgnoreCase(itemName);
    }

    // Przekłada kolejny stos z ekwipunku na wybrany slot
    private boolean refill(MinecraftClient client) {
        if (itemName.isEmpty() && lastItem == null) return false;
        for (int i = 0; i < 36; i++) {
            ItemStack stack = client.player.getInventory().getStack(i);
            if (stack.isEmpty() || stack.getCount() < amount) continue;
            if (itemName.isEmpty() ? stack.getItem() != lastItem : !matches(stack)) continue;
            int slotId = i < 9 ? 36 + i : i;
            client.interactionManager.clickSlot(client.player.playerScreenHandler.syncId,
                slotId, client.player.getInventory().selectedSlot, SlotActionType.SWAP, client.player);
            return true;
        }
        return false;
    }

    private String summary() {
        return "§eOd uruchomienia gry: wystawień " + listedCount + ", na sumę $" + listedValue
            + " (to nie jest zarobek)";
    }

    // Pogrubiona linijka w losowym kolorze
    private void line(FabricClientCommandSource source, String text) {
        source.sendFeedback(Text.literal(text)
            .formatted(COLORS[random.nextInt(COLORS.length)], Formatting.BOLD));
    }

    private int help(FabricClientCommandSource source) {
        line(source, "--- AutoWystaw ---");
        line(source, "/autowystaw gui - okienko ustawień");
        line(source, "/autowystaw start - włącz z ostatnimi ustawieniami");
        line(source, "/autowystaw stop - wyłącz");
        line(source, "/autowystaw status - pokaż ustawienia");
        line(source, "/autowystaw skan <minuty> - zdejmuj stare oferty");
        line(source, "/autowystaw skan stop - wyłącz skan");
        line(source, "/autowystaw min <cena> - cena minimalna przy skanie");
        line(source, "/autowystaw <sekundy> <liczba> <cena>");
        return 1;
    }

    private void start(int s, int a, int p) {
        seconds = s;
        amount = a;
        price = p;
        timer = 60;   // pierwsze wystawienie po 3 sekundach
        active = true;
        lastItem = null;
    }

    private void tick(MinecraftClient client) {
        if (openGui) {
            openGui = false;
            client.setScreen(new Gui());
        }
        if (client.player == null) return;
        scan(client);
        if (!active) priceStep = 0;
        if (priceStep != 0) {
            checkPrice(client);
            return;
        }
        if (step != 0 || !active) return;
        if (--timer > 0) {
            if (timer % 20 == 0) {
                client.player.sendMessage(say("za " + timer / 20 + " s"), true);
            }
            return;
        }
        timer = seconds * 20;
        ItemStack hand = client.player.getMainHandStack();
        boolean ready = !hand.isEmpty() && hand.getCount() >= amount
            && (itemName.isEmpty() || matches(hand));
        if (!ready) {
            if (client.currentScreen != null) {
                timer = 100;
                client.player.sendMessage(say("§eZamknij menu, żebym mógł przełożyć przedmiot"), false);
            } else if (refill(client)) {
                timer = 20;   // wystaw za sekundę
            } else {
                active = false;
                client.player.sendMessage(say("§cNie mam już tego przedmiotu, wyłączam. " + summary()), false);
            }
            return;
        }
        lastItem = hand.getItem();
        if (!priceScan) {
            client.player.sendMessage(say("§7Wysyłam /wystaw " + amount + " " + price), false);
            client.player.networkHandler.sendChatCommand("wystaw " + amount + " " + price);
            listedCount++;
            listedValue += price;
            return;
        }
        if (client.currentScreen != null) {   // poczekaj, aż zamkniesz menu
            timer = 100;
            client.player.sendMessage(say("§eZamknij menu, żebym mógł sprawdzić rynek"), false);
            return;
        }
        scanned = client.player.getMainHandStack().getItem();
        String query = search.isEmpty() ? Registries.ITEM.getId(scanned).getPath() : search;
        client.player.sendMessage(say("§7Sprawdzam /" + marketCommand + " " + query), false);
        client.player.networkHandler.sendChatCommand(
            marketCommand + " " + query);
        priceStep = 1;
        priceWait = 30;
        priceTimeout = 300;
        sortClicks = 0;
    }

    private void scan(MinecraftClient client) {
        if (priceStep != 0) return;
        if (step == 0) {
            if (scanMinutes == 0 || --scanTimer > 0) return;
            if (client.currentScreen != null) {   // nie przeszkadzaj w menu, spróbuj za chwilę
                scanTimer = 100;
                return;
            }
            scanTimer = scanMinutes * 1200;
            client.player.networkHandler.sendChatCommand(marketCommand);
            step = 1;
            stepWait = 20;
            timeout = 200;
            return;
        }
        if (--timeout <= 0) {
            step = 0;
            client.player.sendMessage(say("§cSkan: nie znalazłem menu rynku"), false);
            return;
        }
        if (--stepWait > 0) return;
        stepWait = 20;
        if (!(client.currentScreen instanceof HandledScreen<?> screen)
                || !screen.getTitle().getString().contains("Rynek")) return;

        for (Slot slot : screen.getScreenHandler().slots) {
            if (slot.inventory == client.player.getInventory() || !slot.hasStack()) continue;
            String text = description(slot.getStack());
            if (step == 1 && text.contains("aktywne przedmioty")) {
                click(client, screen, slot, SlotActionType.PICKUP);
                step = 2;
                stepWait = 30;
                return;
            }
            if (step == 2 && text.contains("To jest twój produkt") && age(text) >= scanMinutes * 60) {
                click(client, screen, slot, SlotActionType.QUICK_MOVE); // SHIFT + lewy
                client.player.sendMessage(say("§eZdejmuję niesprzedaną ofertę"), false);
                timeout = 200;
                stepWait = 30;
                return;
            }
        }
        if (step == 2) {   // nie ma już starych ofert
            step = 0;
            client.player.closeHandledScreen();
        }
    }

    private void checkPrice(MinecraftClient client) {
        if (--priceTimeout <= 0) {
            abortPrice(client, "nie udało się sprawdzić rynku");
            return;
        }
        if (--priceWait > 0) return;
        priceWait = 20;
        if (!(client.currentScreen instanceof HandledScreen<?> screen)
                || !screen.getTitle().getString().contains("Rynek")) return;

        // 1. ustaw sortowanie "Najniższej ceny"
        for (Slot slot : screen.getScreenHandler().slots) {
            if (slot.inventory == client.player.getInventory() || !slot.hasStack()) continue;
            if (!description(slot.getStack()).contains("Sortowanie")) continue;
            if (cheapestSelected(slot.getStack())) break;
            if (++sortClicks > 6) {
                abortPrice(client, "nie mogę ustawić sortowania");
                return;
            }
            client.interactionManager.clickSlot(screen.getScreenHandler().syncId,
                slot.id, 1, SlotActionType.PICKUP, client.player);  // prawy klik
            return;
        }

        // 2. znajdź najniższą cenę za sztukę (bez Twoich ofert)
        double lowest = Double.MAX_VALUE;
        for (Slot slot : screen.getScreenHandler().slots) {
            if (slot.inventory == client.player.getInventory() || !slot.hasStack()) continue;
            ItemStack stack = slot.getStack();
            String text = description(stack);
            if (stack.getItem() != scanned || text.contains("To jest twój produkt")) continue;
            double cost = cost(text);
            if (cost > 0) lowest = Math.min(lowest, cost / stack.getCount());
        }
        client.player.closeHandledScreen();
        priceStep = 0;

        if (client.player.getMainHandStack().getItem() != scanned) {
            abortPrice(client, "zmienił się przedmiot w ręce");
            return;
        }
        long sell = Math.max(price, minPrice);   // brak innych ofert = Twoja cena
        if (lowest != Double.MAX_VALUE) {
            sell = Math.max(minPrice, (long) Math.floor(lowest * amount) - 1);
        }
        client.player.sendMessage(say("§aWystawiam za " + sell), false);
        client.player.networkHandler.sendChatCommand("wystaw " + amount + " " + sell);
        listedCount++;
        listedValue += sell;
    }

    private void abortPrice(MinecraftClient client, String reason) {
        priceStep = 0;
        client.player.sendMessage(say("§cNie wystawiam: " + reason), false);
    }

    // Wybrana opcja sortowania jest żółta i podkreślona
    private boolean cheapestSelected(ItemStack stack) {
        LoreComponent lore = stack.get(DataComponentTypes.LORE);
        if (lore == null) return false;
        for (Text line : lore.lines()) {
            String raw = line.getString();
            if (!raw.contains("Najniższej")) continue;
            if (raw.contains("§n")) return true;
            return line.visit((style, part) ->
                style.isUnderlined() ? Optional.of(true) : Optional.empty(), Style.EMPTY).isPresent();
        }
        return false;
    }

    private double cost(String text) {
        Matcher m = COST.matcher(text);
        if (!m.find()) return -1;
        // usuń separatory tysięcy, przecinek dziesiętny zamień na kropkę
        String number = m.group(1).replaceAll("[.,](?=\\d{3}(\\D|$))", "").replace(',', '.');
        try {
            double value = Double.parseDouble(number);
            if (m.group(2).equalsIgnoreCase("k")) value *= 1000;
            if (m.group(2).equalsIgnoreCase("m")) value *= 1000000;
            return value;
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    private void click(MinecraftClient client, HandledScreen<?> screen, Slot slot, SlotActionType type) {
        client.interactionManager.clickSlot(
            screen.getScreenHandler().syncId, slot.id, 0, type, client.player);
    }

    private String description(ItemStack stack) {
        StringBuilder text = new StringBuilder(stack.getName().getString());
        LoreComponent lore = stack.get(DataComponentTypes.LORE);
        if (lore != null) {
            for (Text line : lore.lines()) text.append('\n').append(line.getString());
        }
        return text.toString();
    }

    // Wiek oferty w sekundach: oferta trwa 24h, a opis pokazuje ile zostało
    private int age(String text) {
        Matcher m = EXPIRES.matcher(text);
        if (!m.find() || (m.group(1) == null && m.group(2) == null && m.group(3) == null)) return 0;
        int left = 0;
        if (m.group(1) != null) left += Integer.parseInt(m.group(1)) * 3600;
        if (m.group(2) != null) left += Integer.parseInt(m.group(2)) * 60;
        if (m.group(3) != null) left += Integer.parseInt(m.group(3));
        return 86400 - left;
    }

    private class Gui extends Screen {
        private TextFieldWidget secondsField, amountField, priceField, minField, minutesField, searchField, itemField;
        private String error = "";
        private int x, y;

        Gui() {
            super(Text.literal("AUTO WYSTAW"));
        }

        @Override
        protected void init() {
            x = width / 2 - 170;
            y = height / 2 - 112;
            addDrawableChild(ButtonWidget.builder(Text.literal(statsTab ? "Ustawienia" : "Statystyki"), b -> {
                if (statsTab || save()) {
                    statsTab = !statsTab;
                    clearAndInit();
                }
            }).dimensions(x + 260, y + 3, 76, 18).build());
            if (statsTab) {
                button("Zamknij", 4, () -> close());
                return;
            }
            secondsField = field(x + 90, y + 25, String.valueOf(seconds));
            amountField = field(x + 90, y + 47, String.valueOf(amount));
            priceField = field(x + 90, y + 69, String.valueOf(price));
            minField = field(x + 90, y + 91, String.valueOf(minPrice));
            minutesField = field(x + 265, y + 69, String.valueOf(scanMinutes > 0 ? scanMinutes : lastMinutes));

            searchField = new TextFieldWidget(textRenderer, x + 50, y + 113, 280, 18, Text.empty());
            searchField.setMaxLength(40);
            searchField.setText(search);
            addDrawableChild(searchField);

            itemField = new TextFieldWidget(textRenderer, x + 90, y + 135, 240, 18, Text.empty());
            itemField.setMaxLength(40);
            itemField.setText(itemName);
            addDrawableChild(itemField);

            addDrawableChild(ButtonWidget.builder(priceLabel(), b -> {
                priceScan = !priceScan;
                b.setMessage(priceLabel());
            }).dimensions(x + 175, y + 24, 157, 20).build());

            addDrawableChild(ButtonWidget.builder(offersLabel(), b -> {
                if (scanMinutes > 0) {
                    scanMinutes = 0;
                    step = 0;
                } else if (save()) {
                    scanMinutes = lastMinutes;
                    scanTimer = scanMinutes * 1200;
                }
                b.setMessage(offersLabel());
            }).dimensions(x + 175, y + 46, 157, 20).build());

            addDrawableChild(ButtonWidget.builder(themeLabel(), b -> {
                theme = (theme + 1) % THEMES.length;
                b.setMessage(themeLabel());
            }).dimensions(x + 90, y + 198, 160, 20).build());

            button("§aStart", 0, () -> {
                if (save()) {
                    start(seconds, amount, price);
                }
            });
            button("§cStop", 1, () -> {
                active = false;
                scanMinutes = 0;
                step = 0;
                priceStep = 0;
                client.player.sendMessage(say(summary()), false);
                clearAndInit();
            });
            button("Zapisz", 2, () -> save());
            button("Pomoc", 3, () -> {
                close();
                client.player.networkHandler.sendChatCommand("autowystaw pomoc");
            });
            button("Zamknij", 4, () -> close());
        }

        private void button(String name, int column, Runnable action) {
            addDrawableChild(ButtonWidget.builder(Text.literal(name), b -> action.run())
                .dimensions(x + 7 + column * 66, y + 172, 62, 20).build());
        }

        // Sprawdza pola i zapisuje ustawienia
        private boolean save() {
            int s = number(secondsField);
            int a = number(amountField);
            int p = number(priceField);
            int m = number(minField);
            int min = number(minutesField);
            if (s < 5 || s > 86400) error = "Czas: od 5 do 86400 sekund";
            else if (a < 1 || p < 1 || m < 1) error = "Liczba i ceny muszą być większe od 0";
            else if (min < 1 || min > 1400) error = "Minuty: od 1 do 1400";
            else {
                if (s != seconds && active) timer = s * 20;
                seconds = s;
                amount = a;
                price = p;
                minPrice = m;
                lastMinutes = min;
                if (scanMinutes > 0 && scanMinutes != min) {
                    scanMinutes = min;
                    scanTimer = min * 1200;
                }
                search = searchField.getText().trim();
                itemName = itemField.getText().trim();
                error = "";
                return true;
            }
            return false;
        }

        private Text themeLabel() {
            return Text.literal("Motyw: " + THEME_NAMES[theme]);
        }

        private Text priceLabel() {
            return Text.literal("Skan ceny: " + (priceScan ? "§aWŁ" : "§cWYŁ"));
        }

        private Text offersLabel() {
            return Text.literal("Zdejmuj stare oferty: " + (scanMinutes > 0 ? "§aWŁ" : "§cWYŁ"));
        }

        private TextFieldWidget field(int fx, int fy, String value) {
            TextFieldWidget f = new TextFieldWidget(textRenderer, fx, fy, 65, 18, Text.empty());
            f.setMaxLength(9);
            f.setTextPredicate(t -> t.matches("[0-9]*"));
            f.setText(value);
            addDrawableChild(f);
            return f;
        }

        private int number(TextFieldWidget f) {
            return f.getText().isEmpty() ? 0 : Integer.parseInt(f.getText());
        }

        @Override
        public void renderBackground(DrawContext context, int mouseX, int mouseY, float delta) {
            super.renderBackground(context, mouseX, mouseY, delta);
            int[] c = THEMES[theme];
            context.fill(x, y, x + 340, y + 224, c[0]);
            context.drawBorder(x, y, 340, 224, c[1]);
            center(context, title.getString(), y + 8, c[1]);
            if (statsTab) {
                label(context, "Wysłane wystawienia: " + listedCount, x + 20, y + 45);
                label(context, "Suma wystawionych cen: $" + listedValue, x + 20, y + 65);
                label(context, "Sprzedane: jeszcze nie liczę", x + 20, y + 95);
                label(context, "Zarobek: jeszcze nie liczę", x + 20, y + 115);
                return;
            }
            label(context, "Sekundy:", x + 8, y + 30);
            label(context, "Liczba:", x + 8, y + 52);
            label(context, "Cena:", x + 8, y + 74);
            label(context, "Cena min.:", x + 8, y + 96);
            label(context, "Minuty:", x + 175, y + 74);
            label(context, "/rynek", x + 8, y + 118);
            label(context, "Przedmiot:", x + 8, y + 140);
            if (error.isEmpty()) {
                center(context, active ? "Wystawianie WŁĄCZONE" : "Wystawianie WYŁĄCZONE",
                    y + 158, active ? c[3] : c[4]);
            } else {
                center(context, error, y + 158, c[4]);
            }
        }

        // Pogrubiony tekst bez cienia, czytelny w każdym motywie
        private void center(DrawContext context, String text, int ly, int color) {
            Text bold = Text.literal(text).formatted(Formatting.BOLD);
            context.drawText(textRenderer, bold,
                width / 2 - textRenderer.getWidth(bold) / 2, ly, color, false);
        }

        private void label(DrawContext context, String text, int lx, int ly) {
            context.drawText(textRenderer, Text.literal(text).formatted(Formatting.BOLD),
                lx, ly, THEMES[theme][1], false);
        }

        @Override
        public boolean shouldPause() {
            return false;
        }
    }
}
