/*
 * Copyright 2026 Intave
 *
 * This software is licensed under the PolyForm Perimeter License 1.0.0.
 * You may use this software for any purpose, except for providing to
 * others any product that competes with the software.
 *
 * A copy of the license is available at:
 *   https://polyformproject.org/licenses/perimeter/1.0.0/
 */

package de.jpx3.intave.entity.type;

import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonWriter;
import de.jpx3.intave.codec.JsonStreamCodecs;
import de.jpx3.intave.codec.StreamCodec;

public enum MetadataValueType {
	BYTE, SHORT, INT, FLOAT, STRING, ITEM, LEGACY_POSITION, ROTATIONS,
	VAR_INT, VAR_LONG, BLOCK_STATE, COMPONENT, OPTIONAL_COMPONENT, BOOLEAN, POSITION,
	OPTIONAL_POSITION, OPTIONAL_UUID, NBT, PARTICLE, PARTICLES, VILLAGER,
	OPTIONAL_INT, POSE, GLOBAL_POSITION, VECTOR, QUATERNION, PROFILE, PAINTING;

	static final StreamCodec<JsonReader, JsonWriter, MetadataValueType> JSON_CODEC = JsonStreamCodecs.enumCodec(MetadataValueType.class);
}
