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

import java.util.Locale;

public enum RideableEntityType {
	BOAT,
	CHEST_BOAT,
	LLAMA,
	MINECART,
	RAVAGER,
	SKELETON_HORSE,
	SPIDER,
	HORSE,
	ZOMBIE_HORSE,
	DONKEY,
	MULE,
	PIG,
	STRIDER,
	CAMEL,
	CAMEL_HUSK,
	HAPPY_GHAST,
	NAUTILUS,
	ZOMBIE_NAUTILUS;

	public boolean isHorseFamily() {
		return this == HORSE || this == SKELETON_HORSE || this == ZOMBIE_HORSE || this == DONKEY || this == MULE;
	}

	public static RideableEntityType identifyFrom(
		String entityName
	) {
		String name = entityName.replace("_", "").toLowerCase(Locale.ROOT);
		if (name.endsWith("boat") || name.endsWith("raft")) {
			return name.contains("chest") ? CHEST_BOAT : BOAT;
		}
		switch (name) {
			case "llama":
				return LLAMA;
			case "minecart":
				return MINECART;
			case "ravager":
				return RAVAGER;
			case "pig":
				return PIG;
			case "strider":
				return STRIDER;
			case "camel":
				return CAMEL;
			case "camelhusk":
				return CAMEL_HUSK;
			case "happyghast":
				return HAPPY_GHAST;
			case "nautilus":
				return NAUTILUS;
			case "zombienautilus":
				return ZOMBIE_NAUTILUS;
			case "horse":
				return HORSE;
			case "skeletonhorse":
				return SKELETON_HORSE;
			case "zombiehorse":
				return ZOMBIE_HORSE;
			case "donkey":
				return DONKEY;
			case "mule":
				return MULE;
			case "spider":
				return SPIDER;
		}
		return null;
	}
}
