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

package de.jpx3.intave.item.codec;

import com.viaversion.nbt.tag.CompoundTag;
import de.jpx3.intave.codec.StreamCodec;
import de.jpx3.intave.item.EnchantmentRegistry;
import de.jpx3.intave.item.ItemRegistry;
import de.jpx3.intave.item.ItemStack;
import de.jpx3.intave.share.MinecraftKey;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.ByteBufInputStream;
import io.netty.buffer.ByteBufOutputStream;

import java.io.IOException;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

import static de.jpx3.intave.codec.ByteBufStreamCodecs.COMPOUND_TAG;
import static de.jpx3.intave.codec.ByteBufStreamCodecs.NAMED_COMPOUND_TAG;

/**
 * Optional item stacks in inventory packets through 1.20.4. Null represents an empty stack.
 * Before 1.13 the short ID is followed by count and damage; 1.13 removes damage;
 * 1.13.2 replaces the short ID/sentinel with a presence flag and VarInt ID.
 * 1.7 uses short-prefixed gzip NBT, 1.8 switches to uncompressed NBT and 1.20.2 removes the root name from the network format.
 */
abstract class NbtItemStackCodec implements StreamCodec<ByteBuf, ByteBuf, ItemStack> {
	private static final int MAX_TAG_BYTES = 2 * 1024 * 1024;
	private static final StreamCodec<ByteBuf, ByteBuf, CompoundTag> COMPRESSED_TAG = StreamCodec.of(
		(output, tag) -> {
			if (tag == null) {
				output.writeShort(-1);
				return;
			}
			int start = output.writerIndex();
			output.writeShort(0);
			ByteBuf raw = output.alloc().buffer(256, MAX_TAG_BYTES);
			try (GZIPOutputStream gzip = new GZIPOutputStream(new ByteBufOutputStream(output))) {
				NAMED_COMPOUND_TAG.encode(raw, tag);
				raw.readBytes(gzip, raw.readableBytes());
			} catch (IOException failure) {
				throw new IllegalArgumentException("Cannot compress legacy item tag", failure);
			} finally {
				raw.release();
			}
			int length = output.writerIndex() - start - 2;
			if (length > Short.MAX_VALUE) throw new IllegalArgumentException("Compressed item tag too large");
			output.setShort(start, length);
		}, input -> {
			int length = input.readShort();
			if (length == -1) return null;
			if (length <= 0 || length > input.readableBytes()) throw new IllegalArgumentException("Invalid compressed item tag length");
			ByteBuf raw = input.alloc().buffer(256, MAX_TAG_BYTES);
			try (GZIPInputStream gzip = new GZIPInputStream(new ByteBufInputStream(input.readSlice(length)))) {
				byte[] bytes = new byte[4096];
				for (int n; (n = gzip.read(bytes)) != -1;) {
					if (n > raw.maxWritableBytes()) throw new IllegalArgumentException("Legacy item tag too large");
					raw.writeBytes(bytes, 0, n);
				}
				CompoundTag tag = NAMED_COMPOUND_TAG.decode(raw);
				if (raw.isReadable()) throw new IllegalArgumentException("Trailing legacy item tag data");
				return tag;
			} catch (IOException failure) {
				throw new IllegalArgumentException("Invalid compressed item tag", failure);
			} finally {
				raw.release();
			}
		});

	private final int protocol;
	private final ItemRegistry items;
	private final StreamCodec<ByteBuf, ByteBuf, CompoundTag> tags;

	private final static MinecraftKey AIR = MinecraftKey.withDefaultNamespace("air");

	NbtItemStackCodec(int protocol) {
		if (protocol != 5 && protocol < 47 || protocol >= 766) {
			throw new IllegalArgumentException("Unsupported NBT item protocol " + protocol);
		}
		this.protocol = protocol;
		this.items = ItemRegistry.forProtocol(protocol);
		this.tags = protocol == 5 ? COMPRESSED_TAG : protocol < 764 ? NAMED_COMPOUND_TAG : COMPOUND_TAG;
	}

	@Override
	public final ItemStack decode(ByteBuf input) {
		int start = input.readerIndex();
		try {
			int id = readItemId(input);
			if (id < 0) {
				return null;
			}
			int amount = input.readByte();
			Short data = readLegacyData(input);
			CompoundTag tag = tags.decode(input);
			MinecraftKey type = items.keyById(id);
			if (type == null){
				throw new IllegalArgumentException("Unknown item ID " + id + " in protocol " + protocol);
			}
			if (amount <= 0 || type.equals(AIR)) {
				return null;
			}
			ItemStack stack = new ItemStack(type, amount, protocol);
			stack.setLegacyData(data);
			stack.setTag(tag);
			return stack;
		} catch (RuntimeException failure) {
			input.readerIndex(start);
			throw failure;
		}
	}

	@Override
	public final void encode(ByteBuf output, ItemStack stack) {
		int start = output.writerIndex();
		try {
			if (stack == null) {
				writeItemId(output, -1);
				return;
			}
			if (!acceptsProtocol(stack.protocol())) {
				throw new IllegalArgumentException("NBT item conversion between protocols is not supported");
			}
			int id = items.idOf(stack.type());
			if (id < 0) throw new IllegalArgumentException("Unknown item " + stack.type() + " in protocol " + protocol);
			if (stack.amount() > Byte.MAX_VALUE) throw new IllegalArgumentException("Item count does not fit a signed byte");
			writeItemId(output, id);
			output.writeByte(stack.amount());
			writeLegacyData(output, stack);
			tags.encode(output, stack.nbt());
		} catch (RuntimeException failure) {
			output.writerIndex(start);
			throw failure;
		}
	}

	private boolean acceptsProtocol(int sourceProtocol) {
		if (sourceProtocol == protocol) {
			return true;
		}
		if ((sourceProtocol < 393) != (protocol < 393) || (sourceProtocol < 404) != (protocol < 404)) {
			return false;
		}
		return ItemRegistry.forProtocol(sourceProtocol) == items
			&& EnchantmentRegistry.forProtocol(sourceProtocol) == EnchantmentRegistry.forProtocol(protocol);
	}

	/** Returns a negative ID for an empty stack. */
	protected abstract int readItemId(ByteBuf input);

	protected abstract void writeItemId(ByteBuf output, int id);

	protected Short readLegacyData(ByteBuf input) {
		return null;
	}

	protected void writeLegacyData(ByteBuf output, ItemStack stack) {
		if (stack.hasLegacyData()) throw new IllegalArgumentException("Flattened stacks cannot carry legacy damage data");
	}
}
