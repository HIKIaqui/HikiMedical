package io.github.hiki.medical;

import com.google.gson.JsonElement;
import com.google.gson.JsonPrimitive;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.CycleButton;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.MultiLineEditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;

import java.util.function.BiConsumer;
import java.util.function.Consumer;

import static io.github.hiki.medical.MedicalConfigScreen.text;

final class MedicalConfigValueScreen extends Screen {
    private enum Mode { TEXT, NUMBER, BOOLEAN, JSON, NEW_KEY }

    private final Screen parent;
    private final Component hint;
    private final Mode mode;
    private final BiConsumer<String, JsonElement> apply;
    private final Runnable remove;
    private String input;
    private String key = "";
    private boolean checked;
    private Component status = Component.empty();

    private MedicalConfigValueScreen(Screen parent, Component title, Component hint, Mode mode,
                                     JsonElement initial, BiConsumer<String, JsonElement> apply, Runnable remove) {
        super(title);
        this.parent = parent;
        this.hint = hint;
        this.mode = mode;
        this.apply = apply;
        this.remove = remove;
        this.input = mode == Mode.TEXT || mode == Mode.NUMBER ? initial.getAsString() : MedicalJson.format(initial);
        this.checked = mode == Mode.BOOLEAN && initial.getAsBoolean();
    }

    static Screen scalar(Screen parent, Component title, Component hint, JsonElement initial,
                         Consumer<JsonElement> apply, Runnable remove) {
        Mode mode;
        if (initial.isJsonNull()) {
            mode = Mode.JSON;
        } else {
            var primitive = initial.getAsJsonPrimitive();
            mode = primitive.isBoolean() ? Mode.BOOLEAN : primitive.isNumber() ? Mode.NUMBER : Mode.TEXT;
        }
        return new MedicalConfigValueScreen(parent, title, hint, mode, initial, (key, value) -> apply.accept(value), remove);
    }

    static Screen json(Screen parent, Component title, JsonElement initial, Consumer<JsonElement> apply) {
        return new MedicalConfigValueScreen(parent, title, text("json_hint"), Mode.JSON,
                initial, (key, value) -> apply.accept(value), null);
    }

    static Screen add(Screen parent, JsonElement initial, BiConsumer<String, JsonElement> apply) {
        return new MedicalConfigValueScreen(parent, text("add"), text("json_hint"), Mode.NEW_KEY, initial, apply, null);
    }

    @Override
    protected void init() {
        int span = Math.min(width - 32, 560);
        int left = (width - span) / 2;
        int top = 59;
        switch (mode) {
            case BOOLEAN -> addRenderableWidget(CycleButton.onOffBuilder(checked)
                    .displayOnlyValue().create(left, top, span, 20, title, (button, value) -> checked = value));
            case TEXT, NUMBER -> setInitialFocus(addRenderableWidget(
                    singleLine(left, top, span, title, input, value -> input = value)));
            case JSON, NEW_KEY -> {
                if (mode == Mode.NEW_KEY) {
                    var keyInput = singleLine(left, top, span, text("key"), key, value -> key = value);
                    keyInput.setHint(text("key"));
                    setInitialFocus(addRenderableWidget(keyInput));
                    top += 26;
                }
                var editor = new MultiLineEditBox(font, left, top, span, Math.max(18, height - top - 55),
                        text("json_hint"), text("json"));
                editor.setValue(input);
                editor.setValueListener(value -> input = value);
                addRenderableWidget(editor);
                if (mode == Mode.JSON) {
                    setInitialFocus(editor);
                }
            }
        }

        int buttonCount = remove == null ? 2 : 3;
        int step = Math.min(130, span / buttonCount);
        int x = (width - step * buttonCount) / 2;
        addButton(CommonComponents.GUI_CANCEL, this::onClose, x, step);
        if (remove != null) {
            addButton(text("remove"), () -> {
                remove.run();
                onClose();
            }, x + step, step);
        }
        addButton(text("apply"), this::apply, x + step * (buttonCount - 1), step);
    }

    private EditBox singleLine(int x, int y, int width, Component label, String initial, Consumer<String> responder) {
        var field = new EditBox(font, x, y, width, 20, label);
        field.setMaxLength(Math.max(4096, initial.length()));
        field.setValue(initial);
        field.setResponder(responder);
        return field;
    }

    private void addButton(Component label, Runnable action, int x, int span) {
        addRenderableWidget(Button.builder(label, button -> action.run())
                .bounds(x + 2, height - 26, span - 4, 20).build());
    }

    private void apply() {
        try {
            if (mode == Mode.NEW_KEY && key.isBlank()) {
                throw new IllegalArgumentException(text("key_required").getString());
            }
            JsonElement value = switch (mode) {
                case TEXT -> new JsonPrimitive(input);
                case BOOLEAN -> new JsonPrimitive(checked);
                case NUMBER, JSON, NEW_KEY -> MedicalJson.parseValue(input);
            };
            if (mode == Mode.NUMBER && (!value.isJsonPrimitive() || !value.getAsJsonPrimitive().isNumber())) {
                throw new IllegalArgumentException(text("number_required").getString());
            }
            apply.accept(key.strip(), value);
            onClose();
        } catch (RuntimeException error) {
            status = MedicalConfigScreen.error("edit_failed", error);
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
        int span = Math.min(width - 32, 560);
        graphics.drawWordWrap(font, hint, (width - span) / 2, 28, span, 0xB9CAD2);
        MedicalConfigScreen.drawStatus(graphics, minecraft, width, height, status);
    }
}
