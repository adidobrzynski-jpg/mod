package pl.autowystaw;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.rendering.v1.HudRenderCallback;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.option.Perspective;
import net.minecraft.client.util.InputUtil;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.effect.StatusEffectInstance;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.text.Text;
import org.lwjgl.glfw.GLFW;

import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayDeque;

import static net.fabricmc.fabric.api.client.command.v2.ClientCommandManager.literal;

public class MultiMods implements ClientModInitializer {
    private static final String[] NAMES = {
        "FPS", "TPS", "CPS", "Klawisze", "Zoom (C)", "Kamera 360 (V)", "Koordynaty",
        "Kierunek", "Biom", "Zegar", "Godzina w grze", "Ping", "Zbroja", "Prędkość",
        "Auto sprint", "Efekty", "Licznik totemów", "Wolne sloty", "Czas sesji", "Ostatnia śmierć",
        "Celownik", "Tęczowy HUD", "Serca celu"};
    private static final String[] COLOR_NAMES = {"Zielony", "Czerwony", "Niebieski", "Żółty", "Fioletowy", "Biały"};
    private static final int[] COLORS = {0xFF55FF55, 0xFFFF5555, 0xFF55AAFF, 0xFFFFFF55, 0xFFC77DFF, 0xFFFFFFFF};
    private static int color = 0, thickness = 1;
    private static final String[] MENU_NAMES = {"Fiolet", "Ciemny", "Niebieski", "Zielony", "Czerwony"};
    private static final int[][] MENU_COLORS = {   // tło, pasek, ramka
        {0xE0180C2A, 0xFF5A2A8A, 0xFFC77DFF}, {0xE0101012, 0xFF303038, 0xFF909099},
        {0xE00A1830, 0xFF1D4E89, 0xFF55AAFF}, {0xE00A2214, 0xFF1F6B3A, 0xFF55FF88},
        {0xE02A0A0E, 0xFF8A2030, 0xFFFF6B6B}};
    private static int menuColor = 0;
    private static double plateX = 0.5, plateY = 0.62;   // środek plakietki (ułamek ekranu)
    private static final boolean[] on = new boolean[NAMES.length];

    // Używane przez mixiny
    public static boolean freeLook = false;
    public static float camYaw, camPitch;
    public static float distance = 4.0F;
    private static KeyBinding zoomKey;
    private KeyBinding lookKey, menuKey;
    private Perspective previous;

    private boolean openGui, leftDown, rightDown;
    private final ArrayDeque<Long> left = new ArrayDeque<>(), right = new ArrayDeque<>();
    private final ArrayDeque<long[]> samples = new ArrayDeque<>();
    private int ticks;
    private double lastX, lastZ, speed;
    private String death = "brak";
    private final long started = System.currentTimeMillis();

    public static boolean zooming() {
        return on[4] && zoomKey != null && zoomKey.isPressed();
    }

    private static KeyBinding key(String name, int code) {
        return KeyBindingHelper.registerKeyBinding(
            new KeyBinding(name, InputUtil.Type.KEYSYM, code, "MultiMods"));
    }

    @Override
    public void onInitializeClient() {
        for (int i = 0; i < on.length; i++) on[i] = i != 14 && i != 21;   // auto sprint domyślnie wyłączony
        zoomKey = key("Zoom", GLFW.GLFW_KEY_C);
        lookKey = key("Kamera 360", GLFW.GLFW_KEY_V);
        menuKey = key("Menu MultiMods", GLFW.GLFW_KEY_RIGHT_SHIFT);
        ClientCommandRegistrationCallback.EVENT.register((dispatcher, access) ->
            dispatcher.register(literal("multimods").executes(ctx -> {
                openGui = true;
                return 1;
            })));
        ClientTickEvents.END_CLIENT_TICK.register(this::tick);
        HudRenderCallback.EVENT.register((context, counter) -> render(context));
    }

    private void stopLook(MinecraftClient client) {
        freeLook = false;
        client.options.setPerspective(previous);
    }

    private void tick(MinecraftClient client) {
        while (menuKey.wasPressed()) openGui = true;
        if (openGui) {
            openGui = false;
            client.setScreen(new Menu());
        }
        while (lookKey.wasPressed()) {
            if (freeLook) stopLook(client);
            else if (on[5] && client.player != null) {
                previous = client.options.getPerspective();
                camYaw = client.player.getYaw();
                camPitch = client.player.getPitch();
                client.options.setPerspective(Perspective.THIRD_PERSON_BACK);
                freeLook = true;
            }
        }
        if (freeLook && (!on[5] || client.world == null)) stopLook(client);
        if (client.player == null || client.world == null) {
            samples.clear();
            return;
        }
        if (++ticks % 20 == 0) {
            samples.add(new long[]{System.currentTimeMillis(), client.world.getTime()});
            if (samples.size() > 11) samples.removeFirst();
        }
        var p = client.player;
        speed = Math.hypot(p.getX() - lastX, p.getZ() - lastZ) * 20;
        lastX = p.getX();
        lastZ = p.getZ();
        if (p.getHealth() <= 0) death = p.getBlockX() + " " + p.getBlockY() + " " + p.getBlockZ();
        if (on[14] && client.options.forwardKey.isPressed() && !p.isSneaking()
                && !p.isUsingItem() && !p.horizontalCollision && p.getHungerManager().getFoodLevel() > 6) {
            p.setSprinting(true);
        }
    }

    private String tps() {
        if (samples.size() < 5) return "...";
        long[] a = samples.peekFirst(), b = samples.peekLast();
        double v = (b[1] - a[1]) * 1000.0 / (b[0] - a[0]);
        return String.format("%.1f", Math.max(0, Math.min(20, v)));
    }

    private void clicks(MinecraftClient client) {
        long window = client.getWindow().getHandle(), now = System.currentTimeMillis();
        boolean l = GLFW.glfwGetMouseButton(window, GLFW.GLFW_MOUSE_BUTTON_LEFT) == GLFW.GLFW_PRESS;
        boolean r = GLFW.glfwGetMouseButton(window, GLFW.GLFW_MOUSE_BUTTON_RIGHT) == GLFW.GLFW_PRESS;
        if (l && !leftDown && client.currentScreen == null) left.add(now);
        if (r && !rightDown && client.currentScreen == null) right.add(now);
        leftDown = l;
        rightDown = r;
        while (!left.isEmpty() && now - left.peekFirst() > 1000) left.removeFirst();
        while (!right.isEmpty() && now - right.peekFirst() > 1000) right.removeFirst();
    }

    private int y;

    private void line(DrawContext c, int id, String text) {
        if (!on[id]) return;
        var font = MinecraftClient.getInstance().textRenderer;
        c.fill(3, y, 9 + font.getWidth(text), y + 11, 0x90101020);
        int tint = on[21]
            ? 0xFF000000 | java.awt.Color.HSBtoRGB((System.currentTimeMillis() % 3000) / 3000F + y / 300F, 0.6F, 1F)
            : 0xFFFFFFFF;
        c.fill(3, y, 5, y + 11, on[21] ? tint : 0xFFC77DFF);
        c.drawTextWithShadow(font, text, 7, y + 2, tint);
        y += 12;
    }

    private void render(DrawContext c) {
        MinecraftClient client = MinecraftClient.getInstance();
        var p = client.player;
        if (p == null || client.world == null || client.options.hudHidden) return;
        clicks(client);
        var inv = p.getInventory();
        y = 4;
        line(c, 0, "FPS: " + client.getCurrentFps());
        line(c, 1, "TPS: ~" + tps());
        line(c, 2, "CPS: " + left.size() + " | " + right.size());
        line(c, 6, "XYZ: " + p.getBlockX() + " " + p.getBlockY() + " " + p.getBlockZ());
        line(c, 7, "Kierunek: " + p.getHorizontalFacing().asString());
        line(c, 8, "Biom: " + client.world.getBiome(p.getBlockPos()).getKey()
            .map(k -> k.getValue().getPath()).orElse("?"));
        line(c, 9, "Zegar: " + LocalTime.now().format(DateTimeFormatter.ofPattern("HH:mm")));
        long t = (client.world.getTimeOfDay() + 6000) % 24000;
        line(c, 10, "W grze: " + String.format("%02d:%02d", t / 1000, t % 1000 * 60 / 1000));
        var entry = client.getNetworkHandler().getPlayerListEntry(p.getUuid());
        if (entry != null) line(c, 11, "Ping: " + entry.getLatency() + " ms");
        line(c, 13, String.format("Prędkość: %.1f bl/s", speed));
        if (on[15]) {
            for (StatusEffectInstance e : p.getStatusEffects()) {
                line(c, 15, e.getEffectType().value().getName().getString() + " "
                    + (e.isInfinite() ? "∞" : e.getDuration() / 20 + " s"));
            }
        }
        int totems = 0, free = 0;
        for (int i = 0; i < inv.size(); i++) {
            if (inv.getStack(i).isOf(Items.TOTEM_OF_UNDYING)) totems += inv.getStack(i).getCount();
            if (i < 36 && inv.getStack(i).isEmpty()) free++;
        }
        line(c, 16, "Totemy: " + totems);
        line(c, 17, "Wolne sloty: " + free);
        long s = (System.currentTimeMillis() - started) / 1000;
        line(c, 18, "Sesja: " + s / 3600 + " h " + s / 60 % 60 + " min");
        line(c, 19, "Śmierć: " + death);

        if (on[20] && client.options.getPerspective() == Perspective.FIRST_PERSON) {
            int cx = c.getScaledWindowWidth() / 2, cy = c.getScaledWindowHeight() / 2;
            int a = -thickness / 2, b = a + thickness;
            c.fill(cx - 6, cy + a, cx + 7, cy + b, COLORS[color]);
            c.fill(cx + a, cy - 6, cx + b, cy + 7, COLORS[color]);
        }

        // tylko cel pod celownikiem, z bliska i nie przez ściany
        if (on[22] && client.targetedEntity instanceof LivingEntity target && !target.isInvisible()) {
            plate(c, target.getName().getString(), target.getHealth(), target.getMaxHealth());
        }

        int x = c.getScaledWindowWidth() - 72;
        if (on[3]) {
            cap(c, "W", x + 23, 4, 22, client.options.forwardKey.isPressed());
            cap(c, "A", x, 27, 22, client.options.leftKey.isPressed());
            cap(c, "S", x + 23, 27, 22, client.options.backKey.isPressed());
            cap(c, "D", x + 46, 27, 22, client.options.rightKey.isPressed());
            cap(c, "LPM", x, 50, 33, leftDown);
            cap(c, "PPM", x + 35, 50, 33, rightDown);
            cap(c, "SPACJA", x, 73, 68, client.options.jumpKey.isPressed());
        }
        if (on[12]) {
            for (int i = 0; i < 4; i++) {
                ItemStack a = inv.getStack(39 - i);
                if (a.isEmpty()) continue;
                c.drawItem(a, x + 8, 100 + i * 18);
                if (a.isDamageable()) c.drawTextWithShadow(client.textRenderer,
                    String.valueOf(a.getMaxDamage() - a.getDamage()), x + 28, 104 + i * 18, 0xFFFFFFFF);
            }
        }
    }

    private static void plate(DrawContext c, String name, float health, float max) {
        var font = MinecraftClient.getInstance().textRenderer;
        int w = Math.max(120, font.getWidth(name) + 14), h = 34;
        int x = Math.max(0, Math.min(c.getScaledWindowWidth() - w, (int) (plateX * c.getScaledWindowWidth()) - w / 2));
        int top = Math.max(0, Math.min(c.getScaledWindowHeight() - h, (int) (plateY * c.getScaledWindowHeight()) - h / 2));
        c.fill(x, top, x + w, top + h, 0xD0180C2A);
        c.drawBorder(x, top, w, h, COLORS[color]);
        c.drawCenteredTextWithShadow(font, name, x + w / 2, top + 4, 0xFFFFFFFF);
        float part = Math.max(0, Math.min(1, health / max));
        c.fill(x + 6, top + 17, x + w - 6, top + 29, 0xFF3A0A0A);
        c.fill(x + 6, top + 17, x + 6 + (int) ((w - 12) * part), top + 29, 0xFFCC2233);
        c.drawCenteredTextWithShadow(font, "❤ " + String.format("%.1f / %.0f", health / 2, max / 2),
            x + w / 2, top + 19, 0xFFFFFFFF);
    }

    // Ekran do przeciągania plakietki
    private static class Mover extends Screen {
        Mover() {
            super(Text.literal("Ustaw plakietkę"));
        }

        private boolean move(double mouseX, double mouseY) {
            plateX = mouseX / width;
            plateY = mouseY / height;
            return true;
        }

        @Override
        public boolean mouseClicked(double mouseX, double mouseY, int button) {
            return move(mouseX, mouseY);
        }

        @Override
        public boolean mouseDragged(double mouseX, double mouseY, int button, double dx, double dy) {
            return move(mouseX, mouseY);
        }

        @Override
        public void render(DrawContext c, int mouseX, int mouseY, float delta) {
            super.render(c, mouseX, mouseY, delta);
            c.drawCenteredTextWithShadow(textRenderer, "Przeciągnij plakietkę myszką, ESC zapisuje",
                width / 2, 20, 0xFFFFFF55);
            plate(c, "Przykładowy gracz", 16, 20);
        }

        @Override
        public boolean shouldPause() {
            return false;
        }
    }

    private void cap(DrawContext c, String text, int x, int top, int w, boolean down) {
        var font = MinecraftClient.getInstance().textRenderer;
        c.fill(x, top, x + w, top + 21, down ? 0xE0C77DFF : 0x90101020);
        c.drawText(font, text, x + (w - font.getWidth(text)) / 2, top + 7, 0xFFFFFFFF, false);
    }

    private static class Menu extends Screen {
        Menu() {
            super(Text.literal("MultiMods"));
        }

        @Override
        protected void init() {
            for (int i = 0; i < NAMES.length; i++) {
                int id = i;
                addDrawableChild(ButtonWidget.builder(label(id), b -> {
                    on[id] = !on[id];
                    b.setMessage(label(id));
                }).dimensions(width / 2 - 208 + i % 4 * 105, height / 2 - 60 + i / 4 * 24, 101, 20).build());
            }
            addDrawableChild(ButtonWidget.builder(Text.literal("Przesuń plakietkę"),
                b -> client.setScreen(new Mover()))
                .dimensions(width / 2 - 208 + 3 * 105, height / 2 + 60, 101, 20).build());
            bottom(0, "Celownik: " + COLOR_NAMES[color], b -> {
                color = (color + 1) % COLORS.length;
                b.setMessage(Text.literal("Celownik: " + COLOR_NAMES[color]));
            });
            bottom(1, "Grubość: " + thickness, b -> {
                thickness = thickness % 5 + 1;
                b.setMessage(Text.literal("Grubość: " + thickness));
            });
            bottom(2, "Menu: " + MENU_NAMES[menuColor], b -> {
                menuColor = (menuColor + 1) % MENU_NAMES.length;
                b.setMessage(Text.literal("Menu: " + MENU_NAMES[menuColor]));
            });
            bottom(3, "Zamknij", b -> close());
        }

        private void bottom(int column, String name, ButtonWidget.PressAction action) {
            addDrawableChild(ButtonWidget.builder(Text.literal(name), action)
                .dimensions(width / 2 - 208 + column * 84, height / 2 + 88, 80, 20).build());
        }

        private static Text label(int i) {
            return Text.literal((on[i] ? "§a" : "§7") + NAMES[i]);
        }

        @Override
        public void renderBackground(DrawContext c, int mouseX, int mouseY, float delta) {
            super.renderBackground(c, mouseX, mouseY, delta);
            int x = width / 2 - 214, top = height / 2 - 88;
            int[] m = MENU_COLORS[menuColor];
            c.fill(x, top, x + 428, top + 202, m[0]);
            c.fill(x, top, x + 428, top + 22, m[1]);
            c.drawBorder(x, top, 428, 202, m[2]);
            c.drawCenteredTextWithShadow(textRenderer, "§lMULTIMODS  §r§7zielone = włączone",
                width / 2, top + 7, 0xFFFFFFFF);
        }

        @Override
        public boolean shouldPause() {
            return false;
        }
    }
}
