/*
 * Copyright 2027 Intave
 *
 * This software is licensed under the PolyForm Perimeter License 1.0.0.
 * You may use this software for any purpose, except for providing to
 * others any product that competes with the software.
 *
 * A copy of the license is available at:
 *   https://polyformproject.org/licenses/perimeter/1.0.0/
 */

package de.jpx3.intave.module.mitigate;

import com.google.common.collect.ImmutableBiMap;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonWriter;
import de.jpx3.intave.check.Check;
import de.jpx3.intave.check.combat.Autoclicker;
import de.jpx3.intave.check.combat.Hitbox;
import de.jpx3.intave.check.combat.Killaura;
import de.jpx3.intave.check.combat.Macro;
import de.jpx3.intave.check.interaction.Interaction;
import de.jpx3.intave.check.interaction.Inventory;
import de.jpx3.intave.check.interaction.Scaffold;
import de.jpx3.intave.check.movement.Movement;
import de.jpx3.intave.check.network.Filter;
import de.jpx3.intave.check.network.Protocol;
import de.jpx3.intave.check.network.Timer;
import de.jpx3.intave.check.other.Cloud;
import de.jpx3.intave.codec.JsonStreamCodecs;
import de.jpx3.intave.codec.StreamCodec;
import org.jetbrains.annotations.Nullable;

import java.util.Locale;

import static de.jpx3.intave.codec.JsonStreamCodecs.object;

public class MitigationConfig {
	private static final ImmutableBiMap<String, Class<? extends Check>> SOURCES = ImmutableBiMap.<String, Class<? extends Check>>builder()
		.put("movement", Movement.class)
		.put("interaction", Interaction.class)
		.put("killaura", Killaura.class)
		.put("cloud", Cloud.class)
		.put("hitbox", Hitbox.class)
		.put("autoclicker", Autoclicker.class)
		.put("macro", Macro.class)
		.put("timer", Timer.class)
		.put("protocol", Protocol.class)
		.put("scaffold", Scaffold.class)
		.put("inventory", Inventory.class)
		.put("filter", Filter.class)
		.build();
	public static final StreamCodec<JsonReader, JsonWriter, MitigationConfig> JSON_CODEC = object(
		values -> new MitigationConfig(sourceByName(values.value(0))), sourceField()
	);

	private final String source;

	public MitigationConfig() {
		this(null);
	}

	public MitigationConfig(@Nullable Class<? extends Check> source) {
		this.source = source == null ? null : SOURCES.inverse().get(source);
		if (source != null && this.source == null) {
			throw new IllegalArgumentException("Unknown mitigation source " + source.getName());
		}
	}

	/** Zero keeps the mitigation enabled until explicitly disabled. */
	public long durationMillis() {
		return 0;
	}

	@Nullable
	public Class<? extends Check> source() {
		return source == null ? null : SOURCES.get(source);
	}

	@Nullable
	protected static Class<? extends Check> sourceByName(@Nullable String name) {
		if (name == null) {
			return null;
		}
		Class<? extends Check> check = SOURCES.get(name.toLowerCase(Locale.ROOT));
		if (check == null) {
			throw new IllegalArgumentException("Unknown mitigation source " + name);
		}
		return check;
	}

	protected static <T extends MitigationConfig> JsonStreamCodecs.JsonField<T, String> sourceField() {
		return JsonStreamCodecs.stringField("source", MitigationConfig::sourceName);
	}

	private String sourceName() {
		return source;
	}
}
