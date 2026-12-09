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

package de.jpx3.intave.player.inventory;

import de.jpx3.intave.annotate.Nullable;
import de.jpx3.intave.item.ItemStack;
import de.jpx3.intave.share.MinecraftKey;
import it.unimi.dsi.fastutil.Hash;
import it.unimi.dsi.fastutil.objects.Object2IntOpenCustomHashMap;

import java.util.BitSet;
import java.util.LinkedHashMap;
import java.util.Map;

public final class Menu {
	private static final MinecraftKey INVENTORY = MinecraftKey.withDefaultNamespace("inventory");
	private static final MinecraftKey BREWING_STAND = MinecraftKey.withDefaultNamespace("brewing_stand");
	private static final MinecraftKey BEACON = MinecraftKey.withDefaultNamespace("beacon");
	private static final MinecraftKey ENCHANTMENT = MinecraftKey.withDefaultNamespace("enchantment");
	private static final MinecraftKey ENCHANTING_TABLE = MinecraftKey.withDefaultNamespace("enchanting_table");
	private static final MinecraftKey CRAFTING_TABLE = MinecraftKey.withDefaultNamespace("crafting_table");
	private static final MinecraftKey MERCHANT = MinecraftKey.withDefaultNamespace("merchant");
	private static final MinecraftKey LOOM = MinecraftKey.withDefaultNamespace("loom");
	private static final MinecraftKey CRAFTER = MinecraftKey.withDefaultNamespace("crafter_3x3");

	private static final Hash.Strategy<ItemStack> STACK_IDENTITY = new Hash.Strategy<ItemStack>() {
		@Override public int hashCode(ItemStack stack) { return stack == null ? 0 : stack.itemAndComponentsHash(); }
		@Override public boolean equals(ItemStack a, ItemStack b) { return a == b || a != null && b != null && a.sameItemAndComponents(b); }
	};
	private final PlayerInventory inventory;
	private final long openOrder;
	private final MinecraftKey type;
	final int id;
	final Slot cursor;
	private Slot[] slots;
	private int dragMode = -1;
	private long dragStartOrder;
	private int definiteDragSlots;
	private final Map<Integer, Long> dragSlots = new LinkedHashMap<>();

	Menu(PlayerInventory inventory, Slot[] player) {
		this(inventory, 0, INVENTORY, 0, new Slot[46], new Slot());
		for (int i = 0; i < 5; i++) {
			slots[i] = new Slot();
		}
		for (int i = 36; i <= 39; i++) {
			slots[44 - i] = player[i];
		}
		addPlayerStorage(player, 9);
		slots[45] = player[40];
	}

	Menu(PlayerInventory inventory, int id, MinecraftKey type, long openOrder, Slot[] slots, Slot cursor) {
		this.inventory = inventory;
		this.id = id;
		this.openOrder = openOrder;
		this.type = type;
		this.slots = slots;
		this.cursor = cursor;
		if (id != 0) {
			cursor.setItem(0, null);
		}
	}

	public boolean acknowledgeOpen() {
		return inventory.confirmMenu(openOrder, this);
	}

	Slot[] slots() {
		return slots;
	}

	private String vanillaTypePath() {
		return "minecraft".equals(type.namespace()) ? type.path() : "";
	}

	boolean isChest() {
		switch (vanillaTypePath()) {
			case "container":
			case "chest":
			case "generic_9x1":
			case "generic_9x2":
			case "jukebox":
			case "generic_9x3":
			case "generic_9x4":
			case "generic_9x5":
			case "generic_9x6":
				return true;
			default:
				return false;
		}
	}

	@Nullable Slot slot(int container, int index) {
		return id == container ? Slot.at(slots, index) : null;
	}

	boolean resetDrag() {
		if (dragMode < 0) return false;
		dragMode = -1;
		definiteDragSlots = 0;
		dragSlots.clear();
		return true;
	}

	void resetDragThrough(long order) {
		if (dragStartOrder <= order) resetDrag();
	}

	void drag(int protocol, int index, int button, boolean infiniteMaterials, long order) {
		int phase = button & 3;
		int mode = button >> 2;
		if (button < 0 || mode > 2 || cursor.isCertain() && cursor.item() == null) {
			resetDrag();
			return;
		}
		if (phase == 0) {
			if (!resetDrag() && index == -999 && (mode != 2 || infiniteMaterials)) {
				dragMode = mode;
				dragStartOrder = order;
			}
			return;
		}
		if (mode != dragMode) {
			resetDrag();
			return;
		}
		ItemStack carried = cursor.isCertain() ? cursor.item() : null;
		boolean unlimited = mode == 2 && protocol >= 315;
		if (phase == 1 && validSlot(protocol, index)) {
			Slot slot = slots[index];
			if (!unlimited && carried != null && definiteDragSlots >= carried.amount()) return;
			if (!canSelectForDrag(protocol, index, carried) || dragSlots.containsKey(index)) return;
			dragSlots.put(index, order);
			if (ordinary(slot) && slot.isCertain() && carried != null
				&& (slot.item() == null || slot.item().sameItemAndComponents(carried))) {
				definiteDragSlots++;
			}
			return;
		}
		if (phase == 2 && index == -999 && (unlimited || carried == null || carried.amount() >= definiteDragSlots)) {
			finishDrag(protocol, carried, order);
		}
		resetDrag();
	}

	private void finishDrag(int protocol, @Nullable ItemStack carried, long order) {
		// From 1.17 a single selected slot runs an ordinary pickup with the current stacks.
		if (protocol >= 755 && dragMode == 2 && dragSlots.size() == 1) return;
		boolean changed = false;
		for (Map.Entry<Integer, Long> entry : dragSlots.entrySet()) {
			int selected = entry.getKey();
			Slot slot = slots[selected];
			boolean singlePickup = protocol >= 755 && dragMode != 2 && definiteDragSlots <= 1
				&& (slot.changedSince(entry.getValue()) || cursor.changedSince(entry.getValue()));
			if (!singlePickup) {
				if (!canSelectForDrag(protocol, selected, carried)) continue;
				if (slot.isCertain() && slot.item() != null
					&& slot.item().amount() >= dragSlotLimit(selected, slot.item())) continue;
			}
			invalidate(protocol, selected, order);
			changed = true;
		}
		if (changed) cursor.invalidate(order);
	}

	private boolean canSelectForDrag(int protocol, int index, @Nullable ItemStack carried) {
		Slot slot = slots[index];
		if (index == resultSlot() || !slot.accepts(carried)) return false;
		if (carried != null && slot.inventoryIndex < 0 && !acceptsDragItem(protocol, index, carried)) return false;
		return !slot.isCertain() || slot.item() == null || carried == null
			|| (slot.item().mayStackWith(carried) && slot.item().amount() <= carried.maxStackSize());
	}

	private boolean acceptsDragItem(int protocol, int index, ItemStack stack) {
		String item = stack.type().fullKey();
		switch (vanillaTypePath()) {
			case "enchanting_table": case "enchantment":
				return index != 1 || (protocol < 393 ? item.equals("minecraft:dye") && Short.valueOf((short) 4).equals(stack.legacyData())
					: item.equals("minecraft:lapis_lazuli"));
			case "brewing_stand":
				// From 26.3 the brewing recipe registry defines potion inputs.
				return index >= 3 || protocol >= 777 || item.equals("minecraft:glass_bottle") || item.equals("minecraft:potion")
					|| item.equals("minecraft:splash_potion") || item.equals("minecraft:lingering_potion");
			case "shulker_box":
				return !item.equals("minecraft:shulker_box") && !item.endsWith("_shulker_box");
			default:
				// Other workstation predicates can depend on recipes and tags supplied by the server.
				return true;
		}
	}

	private int dragSlotLimit(int index, ItemStack item) {
		if (slots[index].isArmorSlot() || type.equals(BREWING_STAND) && index < 3
			|| index == 0 && (type.equals(BEACON) || type.equals(ENCHANTMENT) || type.equals(ENCHANTING_TABLE))) return 1;
		return item.maxStackSize();
	}

	void collect(int protocol, int index, int button, boolean infiniteMaterials, long order) {
		if (!validSlot(protocol, index) || button < 0 || button > 1 || !canCollectFrom(protocol, index)) return;
		Slot clicked = slots[index];
		if (clicked.isCertain() && clicked.item() != null && ordinary(clicked) && clicked.canRemove()) return;
		ItemStack carried = cursor.isCertain() ? cursor.item() : null;
		if (cursor.isCertain() && carried == null) return;
		if (carried != null && carried.amount() >= carried.maxStackSize()) return;
		int remaining = carried == null ? Integer.MAX_VALUE : carried.maxStackSize() - carried.amount();
		// An unknown cursor can match several possible items, but already holds at least one of whichever it matches.
		Object2IntOpenCustomHashMap<ItemStack> roomByStack = carried == null ? new Object2IntOpenCustomHashMap<>(STACK_IDENTITY) : null;
		// Vanilla first visits partial stacks in the requested direction, then full stacks.
		BitSet sources = new BitSet();
		for (int pass = 0; pass < 2 && remaining > 0; pass++) {
			for (int i = 0; i < slots.length && remaining > 0; i++) {
				int source = button == 0 ? i : slots.length - 1 - i;
				if (sources.get(source) || !validSlot(protocol, source) || !canCollectFrom(protocol, source)) continue;
				Slot slot = slots[source];
				if (slot.isCertain()) {
					if (!slot.hasCollectibleItem(carried, pass == 1, infiniteMaterials)) continue;
					ItemStack stack = slot.item();
					boolean guaranteedSource = ordinary(slot) && slot.canRemove();
					if (roomByStack != null) {
						int room = roomByStack.getOrDefault(stack, stack.maxStackSize() - 1);
						if (room <= 0) continue;
						if (guaranteedSource) roomByStack.put(stack, room - stack.amount());
					} else if (guaranteedSource && stack.sameItemAndComponents(carried)) {
						remaining -= stack.amount();
					}
				}
				sources.set(source);
			}
		}
		if (!sources.isEmpty()) {
			for (int i = sources.nextSetBit(0); i >= 0; i = sources.nextSetBit(i + 1)) invalidate(protocol, i, order);
			cursor.invalidate(order);
		}
	}

	boolean validSlot(int protocol, int index) {
		return index >= 0 && index < slots.length && !(id == 0 && index == 45 && protocol < 107);
	}

	private boolean ordinary(Slot slot) {
		return slot.inventoryIndex >= 0 || isChest() || id == 0 && slot != slots[0];
	}

	private int resultSlot() {
		if (id == 0) return 0;
		switch (vanillaTypePath()) {
			case "crafting_table": case "crafting": return 0;
			case "stonecutter": return 1;
			case "furnace": case "blast_furnace": case "smoker":
			case "anvil": case "grindstone": case "merchant":
			case "villager": case "cartography": case "cartography_table": return 2;
			case "smithing": return slots.length - 37;
			case "loom": return 3;
			case "crafter_3x3": return slots.length - 1;
			default: return -1;
		}
	}

	private boolean canCollectFrom(int protocol, int index) {
		if (protocol >= 477 && type.equals(MERCHANT)) return false;
		if (index != resultSlot()) return true;
		if (id == 0) return false;
		switch (vanillaTypePath()) {
			case "crafting_table": case "crafting": case "stonecutter": case "smithing":
			case "cartography": case "cartography_table": case "crafter_3x3": return false;
			default: return true;
		}
	}

	private void invalidate(int protocol, int index, long order) {
		slots[index].invalidate(order);
		// Before 1.12 the client also recalculates its crafting result when an ingredient changes.
		if (protocol < 335 && index > 0 && (id == 0 && index <= 4
			|| type.equals(CRAFTING_TABLE) && index <= 9)) slots[0].invalidate(order);
		int result = resultSlot();
		if (index > result || result >= slots.length) return;
		switch (vanillaTypePath()) {
			case "anvil": case "grindstone": case "loom":
			case "smithing": case "stonecutter": case "cartography":
			case "cartography_table": case "merchant": case "villager":
				if (index < result) {
					slots[result].invalidate(order);
				} else {
					// Taking the result consumes inputs. A loom keeps the pattern in slot two.
					int consumed = type.equals(LOOM) ? 2 : result;
					for (int i = 0; i < consumed; i++) {
						if (!slots[i].isCertain() || slots[i].item() != null) slots[i].invalidate(order);
					}
				}
		}
	}

	@Nullable Slot quickMoveDestination(Slot source) {
		int start, end;
		boolean reverse = false;
		if (id == 0) {
			// Hotbar to storage, storage to hotbar, equipped items to either.
			start = source.inventoryIndex >= 9 && source.inventoryIndex < 36 ? 36 : 9;
			end = source.inventoryIndex < 9 ? 36 : 45;
		} else if (isChest() && slots.length > 36) {
			int chestSize = slots.length - 36;
			reverse = source.inventoryIndex < 0;
			start = reverse ? chestSize : 0;
			end = reverse ? slots.length : chestSize;
		} else {
			return null;
		}

		// Vanilla tries merges before empty slots. Only predict a whole-stack move we can resolve.
		Slot empty = null;
		for (int i = start; i < end; i++) {
			Slot slot = slots[i];
			if (!slot.isKnown()) return null;
			if (slot.item() == null) {
				if (empty == null || reverse) empty = slot;
			} else if (slot.item().type().equals(source.item().type())) {
				return null;
			}
		}
		return empty;
	}

	void layout(int size, Slot[] player) {
		if (slots.length == size) {
			return;
		}
		resetDrag();
		slots = new Slot[size];
		int end = size - (type.equals(CRAFTER) ? 1 : 0);
		// Container menus append player storage and the hotbar. The crafter adds its preview last.
		if (end >= 36) {
			addPlayerStorage(player, end - 36);
		}
		for (int i = 0; i < slots.length; i++) {
			if (slots[i] == null) {
				slots[i] = new Slot();
			}
		}
	}

	private void addPlayerStorage(Slot[] player, int firstSlot) {
		System.arraycopy(player, 9, slots, firstSlot, 27);
		System.arraycopy(player, 0, slots, firstSlot + 27, 9);
	}
}
