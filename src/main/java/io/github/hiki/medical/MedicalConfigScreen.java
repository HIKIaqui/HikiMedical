package io.github.hiki.medical;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.ObjectSelectionList;
import net.minecraft.client.gui.navigation.CommonInputs;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.neoforged.fml.ModContainer;
import net.neoforged.neoforge.client.gui.IConfigScreenFactory;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Supplier;

final class MedicalConfigScreen extends Screen {
    private static final String PREFIX = "hiki_medical.config.";
    private static final List<MedicalJson.Section<?>> GAMEPLAY = List.of(InjuryConfig.SECTION, FractureConfig.SECTION,
            InfectionConfig.SECTION,
            SymptomConfig.SECTION, TreatmentConfig.SECTION, PharmaConfig.SECTION, MedicalAttributes.SECTION,
            RadiationConfig.SECTION, MedicalWorldRules.SECTION);
    private final Screen parent;
    private final Path directory;
    private final Consumer<MedicalClientOptions> applyClientOptions;
    private Component status = Component.empty();

    private MedicalConfigScreen(Screen parent, Path directory, Consumer<MedicalClientOptions> applyClientOptions) {
        super(text("title"));
        this.parent = parent;
        this.directory = directory;
        this.applyClientOptions = applyClientOptions;
    }

    static void register(ModContainer container, Path directory, Consumer<MedicalClientOptions> applyClientOptions) {
        IConfigScreenFactory factory = (mod, parent) -> new MedicalConfigScreen(parent, directory, applyClientOptions);
        container.registerExtensionPoint(IConfigScreenFactory.class, factory);
    }

    @Override
    protected void init() {
        var list = new Rows(minecraft, width, height);
        list.add(sectionTitle(MedicalClientOptions.SECTION), Component.literal(MedicalClientOptions.SECTION.filename()),
                () -> open(MedicalClientOptions.SECTION, applyClientOptions));
        for (var section : GAMEPLAY) {
            list.add(sectionTitle(section), Component.literal(section.filename()), () -> open(section, ignored -> {}));
        }
        addRenderableWidget(list);
        addRenderableWidget(Button.builder(CommonComponents.GUI_DONE, button -> onClose())
                .bounds(width / 2 - 75, height - 26, 150, 20).build());
    }

    private <T> void open(MedicalJson.Section<T> section, Consumer<T> apply) {
        Path file = directory.resolve(section.filename());
        try {
            var draft = new Draft<>(section, file, section.open(file), apply);
            status = Component.empty();
            minecraft.setScreen(new Options(this, this, sectionTitle(section),
                    new Value(() -> draft.values, value -> draft.values = value.getAsJsonObject(), null), draft));
        } catch (IOException error) {
            status = error("open_failed", error);
        }
    }

    @Override
    public void onClose() {
        minecraft.setScreen(parent);
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        super.render(graphics, mouseX, mouseY, partialTick);
        graphics.drawCenteredString(font, title, width / 2, 11, 0xFFFFFF);
        graphics.drawCenteredString(font, text("overview_note"), width / 2, 28, 0xA0A0A0);
        drawStatus(graphics, minecraft, width, height, status);
    }

    static void drawStatus(GuiGraphics graphics, Minecraft minecraft, int width, int height, Component message) {
        var font = minecraft.font;
        var lines = font.split(message, width - 32);
        for (int i = 0; i < Math.min(2, lines.size()); i++) {
            graphics.drawCenteredString(font, lines.get(i), width / 2, height - 51 + 10 * i, 0xE3C7A2);
        }
    }

    static Component text(String key, Object... arguments) {
        return Component.translatable(PREFIX + key, arguments);
    }

    static Component error(String key, Exception error) {
        String detail = error.getMessage();
        return text(key, detail == null ? error.getClass().getSimpleName() : detail);
    }

    private static Component sectionTitle(MedicalJson.Section<?> section) {
        return text("section." + section.filename().replace(".json", ""));
    }

    private static Component fieldLabel(String key) {
        String translation = PREFIX + "field." + key;
        return I18n.exists(translation) ? Component.translatable(translation) : Component.literal(key);
    }

    private static Component preview(JsonElement value) {
        if (value.isJsonObject()) {
            return text("fields", value.getAsJsonObject().size());
        }
        if (value.isJsonArray()) {
            return text("entries", value.getAsJsonArray().size());
        }
        if (value.isJsonNull()) {
            return Component.literal("null");
        }
        var primitive = value.getAsJsonPrimitive();
        if (primitive.isBoolean()) {
            return primitive.getAsBoolean() ? CommonComponents.OPTION_ON : CommonComponents.OPTION_OFF;
        }
        return Component.literal(primitive.getAsString());
    }

    private static final class Draft<T> {
        private final MedicalJson.Section<T> section;
        private final Path file;
        private final MedicalJson.Document original;
        private final Consumer<T> apply;
        private JsonObject values;

        private Draft(MedicalJson.Section<T> section, Path file, MedicalJson.Document original, Consumer<T> apply) {
            this.section = section;
            this.file = file;
            this.original = original;
            this.apply = apply;
            this.values = original.values();
        }

        private void save() throws IOException {
            apply.accept(section.save(file, original, values));
        }
    }

    private record Value(Supplier<JsonElement> read, Consumer<JsonElement> write, Runnable remove) {}

    private static final class Options extends Screen {
        private final MedicalConfigScreen home;
        private final Screen parent;
        private final Value node;
        private final Draft<?> draft;
        private final boolean root;
        private Component status;
        private Rows rows;
        private double scroll;

        private Options(MedicalConfigScreen home, Screen parent, Component title, Value node, Draft<?> draft) {
            super(title);
            this.home = home;
            this.parent = parent;
            this.node = node;
            this.draft = draft;
            this.root = parent == home;
            this.status = root && draft.original.malformed() ? text("malformed_file") : Component.empty();
        }

        @Override
        protected void init() {
            rows = new Rows(minecraft, width, height);
            JsonElement value = node.read().get();
            if (value.isJsonObject()) {
                var object = value.getAsJsonObject();
                for (var entry : object.entrySet()) {
                    String key = entry.getKey();
                    addRow(fieldLabel(key), key, new Value(() -> object.get(key),
                            replacement -> object.add(key, replacement), () -> object.remove(key)));
                }
            } else {
                var array = value.getAsJsonArray();
                for (int i = 0; i < array.size(); i++) {
                    int index = i;
                    addRow(text("entry", index + 1), "", new Value(() -> array.get(index),
                            replacement -> array.set(index, replacement), () -> array.remove(index)));
                }
            }
            rows.setScrollAmount(scroll);
            addRenderableWidget(rows);

            int buttonCount = root || node.remove() != null ? 4 : 3;
            int span = Math.min(width - 24, 520);
            int step = span / buttonCount;
            int left = (width - step * buttonCount) / 2;
            addButton(text("add"), this::addValue, left, step);
            addButton(text("json"), this::editJson, left + step, step);
            if (root) {
                addButton(text("save"), this::save, left + step * 2, step);
            } else if (node.remove() != null) {
                addButton(text("remove"), () -> {
                    node.remove().run();
                    onClose();
                }, left + step * 2, step);
            }
            addButton(root ? CommonComponents.GUI_CANCEL : CommonComponents.GUI_BACK, this::onClose,
                    left + step * (buttonCount - 1), step);
        }

        private void addButton(Component label, Runnable action, int x, int span) {
            addRenderableWidget(Button.builder(label, button -> action.run())
                    .bounds(x + 2, height - 26, span - 4, 20).build());
        }

        private void addRow(Component label, String key, Value child) {
            JsonElement value = child.read().get();
            rows.add(label, preview(value), () -> {
                if (value.isJsonObject() || value.isJsonArray()) {
                    minecraft.setScreen(new Options(home, this, label, child, draft));
                } else {
                    Component hint = key.equals("presyncope_blackout_ticks") ? text("blackout_hint") : Component.empty();
                    minecraft.setScreen(MedicalConfigValueScreen.scalar(this, label, hint, value,
                            child.write(), child.remove()));
                }
            });
        }

        private void addValue() {
            JsonElement value = node.read().get();
            if (value.isJsonObject()) {
                var object = value.getAsJsonObject();
                minecraft.setScreen(MedicalConfigValueScreen.add(this, new JsonObject(), (key, entry) -> {
                    if (object.has(key)) {
                        throw new IllegalArgumentException(text("duplicate_key", key).getString());
                    }
                    object.add(key, entry);
                }));
            } else {
                var array = value.getAsJsonArray();
                JsonElement template = array.isEmpty() ? new JsonObject() : array.get(array.size() - 1);
                minecraft.setScreen(MedicalConfigValueScreen.json(this, text("add"), template, array::add));
            }
        }

        private void editJson() {
            JsonElement previous = node.read().get();
            minecraft.setScreen(MedicalConfigValueScreen.json(this, title, previous, updated -> {
                if (previous.isJsonArray() != updated.isJsonArray() || previous.isJsonObject() != updated.isJsonObject()) {
                    throw new IllegalArgumentException(text("keep_type").getString());
                }
                node.write().accept(updated);
            }));
        }

        private void save() {
            try {
                draft.save();
                home.status = text(draft.section == MedicalClientOptions.SECTION ? "saved_now" : "saved_restart");
                onClose();
            } catch (IOException | RuntimeException error) {
                status = error("save_failed", error);
            }
        }

        @Override
        public void removed() {
            if (rows != null) {
                scroll = rows.getScrollAmount();
            }
        }

        @Override
        public void onClose() {
            minecraft.setScreen(parent);
        }

        @Override
        public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
            super.render(graphics, mouseX, mouseY, partialTick);
            graphics.drawCenteredString(font, title, width / 2, 11, 0xFFFFFF);
            graphics.drawCenteredString(font, text(draft.section == MedicalClientOptions.SECTION
                    ? "client_note" : "gameplay_note"), width / 2, 28, 0xA0A0A0);
            drawStatus(graphics, minecraft, width, height, status);
        }
    }

    private static final class Rows extends ObjectSelectionList<Row> {
        private Rows(Minecraft minecraft, int width, int height) {
            super(minecraft, width, Math.max(0, height - 100), 43, 24);
        }

        private void add(Component label, Component value, Runnable action) {
            addEntry(new Row(minecraft, label, value, action));
        }

        @Override
        public int getRowWidth() {
            return Math.min(width - 38, 560);
        }

        @Override
        protected int getScrollbarPosition() {
            return getRowRight() + 5;
        }
    }

    private static final class Row extends ObjectSelectionList.Entry<Row> {
        private final Minecraft minecraft;
        private final Component label;
        private final Component value;
        private final Runnable action;

        private Row(Minecraft minecraft, Component label, Component value, Runnable action) {
            this.minecraft = minecraft;
            this.label = label;
            this.value = value;
            this.action = action;
        }

        @Override
        public Component getNarration() {
            return label.copy().append(" ").append(value);
        }

        @Override
        public boolean mouseClicked(double x, double y, int button) {
            if (button != 0) {
                return false;
            }
            action.run();
            return true;
        }

        @Override
        public boolean keyPressed(int key, int scanCode, int modifiers) {
            if (!CommonInputs.selected(key)) {
                return false;
            }
            action.run();
            return true;
        }

        @Override
        public void render(GuiGraphics graphics, int index, int y, int x, int width, int height,
                           int mouseX, int mouseY, boolean hovered, float partialTick) {
            var font = minecraft.font;
            int split = width * 55 / 100;
            graphics.fill(x, y, x + width, y + height, hovered ? 0x703D4E57 : 0x40242B30);
            graphics.drawString(font, fit(font, label, split - 12), x + 6, y + 7, 0xFFFFFF);
            graphics.drawString(font, fit(font, value, width - split - 22),
                    x + split, y + 7, 0xB9CAD2);
            graphics.drawString(font, "›", x + width - 12, y + 7, 0xC3D9E2);
            if (hovered && (font.width(label) > split - 12 || font.width(value) > width - split - 22)
                    && minecraft.screen != null) {
                minecraft.screen.setTooltipForNextRenderPass(getNarration());
            }
        }

        private static String fit(Font font, Component label, int width) {
            String value = label.getString();
            return font.width(value) <= width ? value : font.plainSubstrByWidth(value, width - font.width("…")) + "…";
        }
    }
}
