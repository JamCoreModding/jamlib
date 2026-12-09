package io.github.jamalam360.jamlib.client.impl.config.entry;

import com.google.gson.Gson;
import io.github.jamalam360.jamlib.JamLib;
import io.github.jamalam360.jamlib.client.impl.config.ConfigScreen;
import io.github.jamalam360.jamlib.client.impl.mixinsupport.MutableSpriteImageWidget$Sprite;
import io.github.jamalam360.jamlib.api.config.ConfigExtensions;
import io.github.jamalam360.jamlib.api.config.ConfigManager;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.ImageWidget;
import net.minecraft.client.gui.components.SpriteIconButton;
import net.minecraft.client.gui.components.StringWidget;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.locale.Language;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

public abstract class ConfigEntry<T, V> {
	private static final Gson GSON = new Gson();
	protected final ConfigField<T, V> field;
	protected final ConfigManager<T> configManager;
	protected final V originalValue;
	private final String translationKey;
	@Nullable
	private final Component tooltip;
	protected ImageWidget validationIcon;
	@Nullable
	protected List<ConfigExtensions.ValidationError> errors;
	private boolean recreateWidgetsNextTick = false;

	@SuppressWarnings({"rawtypes", "unchecked"})
	public static <T, V> ConfigEntry<T, V> createFromField(String modId, String configName, Field field) {
		Class<?> c = field.getType();

		if (c == boolean.class) {
			return new BooleanConfigEntry<>(modId, configName, new FieldConfigField(field));
		} else if (c == float.class || c == double.class || c == int.class || c == long.class) {
			return new NumberConfigEntry<>(modId, configName, new FieldConfigField(field));
		} else if (c == String.class) {
			return new StringConfigEntry<>(modId, configName, new FieldConfigField(field));
		} else if (c.isEnum()) {
			return new EnumConfigEntry<>(modId, configName, new FieldConfigField(field));
		} else if (Collection.class.isAssignableFrom(c)) {
			return new ListConfigEntry<>(modId, configName, new FieldConfigField(field));
		} else {
			throw new IllegalArgumentException("Unsupported config field type " + c);
		}
	}

	public ConfigEntry(String modId, String configName, ConfigField<T, V> field) {
		this.field = field;
		//noinspection unchecked
		this.configManager = (ConfigManager<T>) ConfigManager.MANAGERS.get(new ConfigManager.Key(modId, configName));
		this.originalValue = this.cloneObject(this.getFieldValue());
		this.translationKey = ConfigScreen.createTranslationKey(modId, configName, field.getName());

		if (Language.getInstance().has(this.translationKey + ".tooltip")) {
			this.tooltip = Component.translatable(this.translationKey + ".tooltip");
		} else {
			this.tooltip = null;
		}
	}

	public List<AbstractWidget> createWidgets(int width) {
		List<AbstractWidget> widgets = new ArrayList<>();

        StringWidget title = new StringWidget(12, Minecraft.getInstance().font.lineHeight / 2 + 1, width / 2 - 10, Minecraft.getInstance().font.lineHeight, Component.translatable(this.translationKey), Minecraft.getInstance().font).setMaxWidth(width / 2 - 10, StringWidget.TextOverflow.SCROLLING);

		if (this.tooltip != null) {
			title.setTooltip(Tooltip.create(this.tooltip));
		}

		widgets.add(title);

		this.validationIcon = ImageWidget.sprite(20, 20, JamLib.id("validation_warning"));
		this.validationIcon.setX(width - 212);
		this.validationIcon.setY(0);
		this.validationIcon.setTooltip(Tooltip.create(Component.translatable("config.jamlib.requires_restart_tooltip")));
		this.validationIcon.setVisible(false);
		widgets.add(this.validationIcon);

		widgets.addAll(this.createElementWidgets(width - 188, 150));

		SpriteIconButton resetButton = SpriteIconButton.builder(Component.translatable("config.jamlib.reset"), (button) -> this.resetToDefault(), true).sprite(JamLib.id("reset"), 16, 16).size(20, 20).build();
		resetButton.setX(width - 30);
		resetButton.setY(0);
		resetButton.setTooltip(Tooltip.create(Component.translatable("config.jamlib.reset_tooltip")));
		widgets.add(resetButton);

		return widgets;
	}

	public abstract List<AbstractWidget> createElementWidgets(int left, int width);

	public void onChange() {
		this.validate();
	}

	protected void validate() {
		V newValue = this.getFieldValue();

		if (this.configManager.get() instanceof ConfigExtensions<?>) {
			@SuppressWarnings("unchecked") ConfigExtensions<T> ext = (ConfigExtensions<T>) this.configManager.get();
			this.errors = ext.getValidationErrors(this.configManager, new ConfigExtensions.FieldValidationInfo(this.field.getName(), newValue, this.originalValue, this.field.getBackingField()));
			this.errors.sort((o1, o2) -> o2.type().ordinal() - o1.type().ordinal());
			this.updateValidationIcon();
		}
	}

	protected void updateValidationIcon() {
		if (this.validationIcon != null) {
			if (this.isValid()) {
				this.validationIcon.setVisible(false);
			} else {
				this.validationIcon.setVisible(true);
				((MutableSpriteImageWidget$Sprite) this.validationIcon).setSprite(this.errors.getFirst().type().getTexture());
				this.validationIcon.setTooltip(Tooltip.create(this.errors.getFirst().message()));
			}
		}
	}

	@Nullable
	public List<AbstractWidget> getNewWidgets(int width) {
		if (this.recreateWidgetsNextTick) {
			this.recreateWidgetsNextTick = false;
			return this.createWidgets(width);
		} else {
			return null;
		}
	}

	public void recreateWidgetsNextTick() {
		this.recreateWidgetsNextTick = true;
	}

	public boolean hasChanged() {
		return this.getFieldValue().equals(this.originalValue);
	}

	public boolean isValid() {
		return this.errors == null || this.errors.stream().noneMatch(e -> e.type() == ConfigExtensions.ValidationError.Type.ERROR);
	}

	public Component getName() {
		return Component.translatable(this.translationKey);
	}

	protected void resetToDefault() {
		this.setFieldValue(this.getDefaultValue());
	}

	protected V getFieldValue() {
		return this.field.getValue(this.configManager);
	}

	protected void setFieldValue(V v) {
		Object realValue = v;

		if (v instanceof Number n) {
			Class<?> c = this.field.getElementType();

			if (c == double.class || c == Double.class) {
				realValue = n.doubleValue();
			} else if (c == float.class || c == Float.class) {
				realValue = n.floatValue();
			} else if (c == int.class || c == Integer.class) {
				realValue = n.intValue();
			} else if (c == long.class || c == Long.class) {
				realValue = n.longValue();
			}
		}

		//noinspection unchecked
		this.field.setValue(this.configManager, (V) realValue);
		this.onChange();
	}

	private V getDefaultValue() {
		try {
			T defaultConfig = this.configManager.getConfigClass().getConstructor().newInstance();
			//noinspection unchecked
			return (V) this.field.getBackingField().get(defaultConfig);
		} catch (InstantiationException | IllegalAccessException | InvocationTargetException |
		         NoSuchMethodException e) {
			throw new RuntimeException("Failed to get default config for config " + this.configManager.getConfigClass(), e);
		}
	}

	private V cloneObject(V object) {
		if (object == null) {
			return null;
		}

		//noinspection unchecked
		return (V) GSON.fromJson(GSON.toJson(object), object.getClass());
	}
}
