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

package de.jpx3.intave.packet.wire.chunk;

import de.jpx3.intave.codec.ByteBufStreamCodecs;
import de.jpx3.intave.codec.StreamCodec;
import de.jpx3.intave.packet.contract.mutable.MutableMapChunkBulkPacket;
import de.jpx3.intave.packet.wire.AbstractMutable;
import de.jpx3.intave.world.ChunkColumn;
import de.jpx3.intave.world.ChunkSection;
import de.jpx3.intave.world.PositionedChunkColumn;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public final class MapChunkBulkWirePacket {
	private MapChunkBulkWirePacket() {}

	public static List<Class<?>> registeredClasses() {
		return java.util.Arrays.asList(Protocol5.class, Protocol47.class);
	}

	static abstract class Base extends AbstractMutable implements MutableMapChunkBulkPacket {
		protected boolean skyLight;
		protected List<PositionedChunkColumn> chunks;

		Base() {
			this(false, Collections.emptyList());
		}

		Base(boolean skyLight, List<PositionedChunkColumn> chunks) {
			this.chunks = checkedChunks(skyLight, chunks);
			this.skyLight = skyLight;
		}

		Base(boolean skyLight, int[] x, int[] z, int[] masks, byte[] data) {
			ByteBuf input = Unpooled.wrappedBuffer(data);
			try {
				this.chunks = readChunks(input, skyLight, x, z, masks);
				if (input.isReadable()) {
					throw new IllegalArgumentException("Trailing bulk chunk data");
				}
				this.skyLight = skyLight;
			} finally {
				input.release();
			}
		}
		@Override
		public int chunkCount() {
			return chunks.size();
		}

		@Override
		public int chunkX(int index) {
			return chunks.get(index).x();
		}

		@Override
		public int chunkZ(int index) {
			return chunks.get(index).z();
		}

		@Override
		public ChunkColumn chunkData(int chunkIndex) {
			return chunks.get(chunkIndex).data();
		}

		@Override
		public boolean skyLight() {
			return skyLight;
		}

		@Override
		public List<PositionedChunkColumn> chunks() {
			return chunks;
		}

		@Override
		public void setChunks(boolean skyLight, List<PositionedChunkColumn> chunks) {
			markMutated();
			this.chunks = checkedChunks(skyLight, chunks);
			this.skyLight = skyLight;
		}

		@Override
		public void setChunkCoordinates(int index, int x, int z) {
			markMutated();
			PositionedChunkColumn previous = chunks.get(index);
			List<PositionedChunkColumn> copy = new ArrayList<>(chunks);
			copy.set(index, new PositionedChunkColumn(x, z, previous.sectionMask(), previous.data()));
			chunks = Collections.unmodifiableList(copy);
		}

		static List<PositionedChunkColumn> readChunks(ByteBuf input, boolean skyLight, int[] x, int[] z, int[] masks) {
			if (x.length != z.length || x.length != masks.length) {
				throw new IllegalArgumentException("Chunk header counts differ");
			}
			List<PositionedChunkColumn> chunks = new ArrayList<>(x.length);
			for (int i = 0; i < x.length; i++) {
				chunks.add(PositionedChunkColumn.streamCodec(x[i], z[i], masks[i], skyLight).decode(input));
			}
			return Collections.unmodifiableList(chunks);
		}

		private static List<PositionedChunkColumn> checkedChunks(boolean skyLight, List<PositionedChunkColumn> chunks) {
			List<PositionedChunkColumn> copy = new ArrayList<>(chunks);
			for (PositionedChunkColumn chunk : copy) {
				for (ChunkSection section : chunk.data().sections()) {
					if (section.blockLight() == null || (section.skyLight() != null) != skyLight || section.biomes() != null) {
						throw new IllegalArgumentException("Chunk sections do not match the legacy light format");
					}
				}
			}
			return Collections.unmodifiableList(copy);
		}
	}

	static final class Protocol5 extends Base {
		public static final StreamCodec<ByteBuf, ByteBuf, Protocol5> STREAM_CODEC = StreamCodec.of(
			(output, packet) -> {
				List<LegacyChunkColumn> headers = new ArrayList<>();
				ByteBuf raw = Unpooled.buffer(256, ChunkColumn.MAX_BYTES * 8);
				try {
					for (PositionedChunkColumn chunk : packet.chunks) {
						LegacyChunkColumn column = new LegacyChunkColumn(chunk.x(), chunk.z(), chunk.sectionMask(), true, chunk.data());
						headers.add(column);
						column.write(raw, chunk.data(), packet.skyLight);
					}
					byte[] compressed = LegacyChunkColumn.deflate(raw);
					output.writeShort(headers.size()).writeInt(compressed.length).writeBoolean(packet.skyLight).writeBytes(compressed);
					for (LegacyChunkColumn column : headers) {
						output.writeInt(column.x).writeInt(column.z).writeShort(column.mask).writeShort(column.addMask);
					}
				} finally {
					raw.release();
				}
			}, input -> {
				int count = input.readUnsignedShort();
				int length = input.readInt();
				boolean sky = input.readBoolean();
				if (length < 0 || input.readableBytes() - length != count * 12) {
					throw new IllegalArgumentException("Invalid bulk chunk length");
				}
				byte[] compressed = ByteBufStreamCodecs.bytes(input, length);
				List<LegacyChunkColumn> headers = new ArrayList<>(count);
				int size = 0;
				for (int i = 0; i < count; i++) {
					LegacyChunkColumn column = new LegacyChunkColumn(input.readInt(), input.readInt(),
						input.readUnsignedShort(), input.readUnsignedShort(), true);
					size += column.length(sky);
					if (size > ChunkColumn.MAX_BYTES * 8) {
						throw new IllegalArgumentException("Bulk chunk data too large");
					}
					headers.add(column);
				}
				ByteBuf raw = LegacyChunkColumn.inflate(compressed, size);
				try {
					if (raw.readableBytes() != size) {
						throw new IllegalArgumentException("Incomplete legacy bulk chunk");
					}
					List<PositionedChunkColumn> chunks = new ArrayList<>(count);
					for (LegacyChunkColumn column : headers) {
						chunks.add(new PositionedChunkColumn(column.x, column.z, column.mask, column.read(raw, sky)));
					}
					return new Protocol5(sky, chunks);
				} finally {
					raw.release();
				}
			});

		Protocol5() {}
		private Protocol5(boolean sky, List<PositionedChunkColumn> chunks) { super(sky, chunks); }
		@Override public boolean appliesTo(int protocol) { return protocol == 5; }
	}

	static final class Protocol47 extends Base {
		public static final StreamCodec<ByteBuf, ByteBuf, Protocol47> STREAM_CODEC = StreamCodec.of(
			(output, packet) -> {
				output.writeBoolean(packet.skyLight);
				ByteBufStreamCodecs.VARINT.encode(output, packet.chunks.size());
				for (PositionedChunkColumn chunk : packet.chunks) {
					output.writeInt(chunk.x()).writeInt(chunk.z()).writeShort(chunk.sectionMask());
				}
				for (PositionedChunkColumn chunk : packet.chunks) {
					PositionedChunkColumn.streamCodec(chunk.x(), chunk.z(), chunk.sectionMask(), packet.skyLight).encode(output, chunk);
				}
			}, input -> {
				boolean skyLight = input.readBoolean();
				int count = ByteBufStreamCodecs.count(input, input.readableBytes() / 10);
				int[] x = new int[count], z = new int[count], masks = new int[count];
				for (int i = 0; i < count; i++) {
					x[i] = input.readInt();
					z[i] = input.readInt();
					masks[i] = input.readUnsignedShort();
				}
				return new Protocol47(skyLight, readChunks(input, skyLight, x, z, masks));
			}
		);

		Protocol47() {}
		Protocol47(boolean sky, List<PositionedChunkColumn> chunks) { super(sky, chunks); }
		Protocol47(boolean sky, int[] x, int[] z, int[] masks, byte[] data) { super(sky, x, z, masks, data); }
		@Override public boolean appliesTo(int protocol) { return protocol >= 47 && protocol < 107; }
	}
}
