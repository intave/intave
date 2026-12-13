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

package de.jpx3.intave.share;

import java.util.*;

public final class PlayerProfile {
	public final UUID id;
	public final String name;
	public final List<Property> properties;

	public PlayerProfile(UUID id, String name, List<Property> properties) {
		this.id = Objects.requireNonNull(id);
		this.name = Objects.requireNonNull(name);
		this.properties = Collections.unmodifiableList(new ArrayList<>(properties));
	}

	public UUID id() {
		return id;
	}

	public String name() {
		return name;
	}

	public List<Property> properties() {
		return properties;
	}

	@Override
	public boolean equals(Object o) {
		if (o == null || getClass() != o.getClass()) return false;
		PlayerProfile that = (PlayerProfile) o;
		return id.equals(that.id) && name.equals(that.name) && properties.equals(that.properties);
	}

	@Override
	public int hashCode() {
		int result = id.hashCode();
		result = 31 * result + name.hashCode();
		result = 31 * result + properties.hashCode();
		return result;
	}

	@Override
	public String toString() {
		return "PlayerProfile{" +
			"id=" + id +
			", name='" + name + '\'' +
			", properties=" + properties +
			'}';
	}

	public static final class Property {
		public final String name;
		public final String value;
		public final String signature;

		public Property(String name, String value, String signature) {
			this.name = Objects.requireNonNull(name);
			this.value = Objects.requireNonNull(value);
			this.signature = signature;
		}

		public String name() {
			return name;
		}

		public String value() {
			return value;
		}

		public String signature() {
			return signature;
		}

		@Override
		public boolean equals(Object o) {
			if (o == null || getClass() != o.getClass()) return false;
			Property property = (Property) o;
			return name.equals(property.name) && value.equals(property.value) && Objects.equals(signature, property.signature);
		}

		@Override
		public int hashCode() {
			int result = name.hashCode();
			result = 31 * result + value.hashCode();
			result = 31 * result + Objects.hashCode(signature);
			return result;
		}

		@Override
		public String toString() {
			return "Property{" +
				"name='" + name + '\'' +
				", value='" + value + '\'' +
				", signature='" + signature + '\'' +
				'}';
		}
	}
}
