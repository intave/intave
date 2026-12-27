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

package de.jpx3.intave.packet.wire.block;

import de.jpx3.intave.block.Block;
import de.jpx3.intave.block.Blocks;
import de.jpx3.intave.block.type.Material;
import de.jpx3.intave.codec.StreamCodec;
import de.jpx3.intave.packet.contract.mutable.MutableBlockActionPacket;
import de.jpx3.intave.packet.wire.AbstractMutable;
import de.jpx3.intave.share.BlockPosition;
import io.netty.buffer.ByteBuf;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

import static de.jpx3.intave.codec.ByteBufStreamCodecs.VARINT;

public final class BlockActionWirePacket {
	private BlockActionWirePacket() {
	}

	public static List<Class<?>> registeredClasses() {
		return Collections.unmodifiableList(Arrays.<Class<?>>asList(
			Protocol5.class, Protocol47.class, Protocol107.class, Protocol210.class, Protocol315.class, Protocol335.class,
			Protocol393.class, Protocol401.class, Protocol477.class, Protocol573.class, Protocol735.class,
			Protocol755.class, Protocol759.class, Protocol761.class, Protocol762.class, Protocol763.class,
			Protocol765.class, Protocol766.class, Protocol768.class, Protocol769.class, Protocol770.class,
			Protocol771.class, Protocol773.class, Protocol775.class, Protocol776.class, Protocol777.class, Protocol778.class
		));
	}

	private abstract static class Base extends AbstractMutable implements MutableBlockActionPacket {
		private final int registryProtocol;
		private final StreamCodec<ByteBuf, ByteBuf, BlockPosition> positionCodec;
		private BlockPosition position = BlockPosition.ORIGIN;
		private int action, data, blockId;

		Base(int registryProtocol) {
			this.registryProtocol = registryProtocol;
			positionCodec = registryProtocol == 5 ? BlockPosition.SHORT_Y_STREAM_CODEC
				: registryProtocol < 477 ? BlockPosition.LEGACY_STREAM_CODEC : BlockPosition.WIRE_STREAM_CODEC;
		}

		final void read(ByteBuf input) {
			position = positionCodec.decode(input);
			action = input.readUnsignedByte();
			data = input.readUnsignedByte();
			blockId = VARINT.decode(input);
		}

		final void write(ByteBuf output) {
			positionCodec.encode(output, position);
			output.writeByte(action).writeByte(data);
			VARINT.encode(output, blockId);
		}

		@Override
		public BlockPosition blockPosition() {
			return position;
		}

		@Override
		public int action() {
			return action;
		}

		@Override
		public int data() {
			return data;
		}

		@Override
		public Material blockType() {
			Block block = Blocks.forProtocol(registryProtocol).blockById(registryProtocol < 393 ? blockId & 4095 : blockId);
			return block == null ? null : block.material();
		}

		@Override
		public void setBlockType(Material material) {
			blockId = Blocks.forProtocol(registryProtocol).blockId(material);
			markMutated();
		}

		@Override
		public void setBlockPosition(BlockPosition position) {
			this.position = Objects.requireNonNull(position, "position");
			markMutated();
		}

		@Override
		public void setAction(int action) {
			if ((action & ~255) != 0) throw new IllegalArgumentException("Invalid block action byte: " + action);
			this.action = action;
			markMutated();
		}

		@Override
		public void setData(int data) {
			if ((data & ~255) != 0) throw new IllegalArgumentException("Invalid block action data byte: " + data);
			this.data = data;
			markMutated();
		}
	}

	static final class Protocol5 extends Base {
		static final StreamCodec<ByteBuf, ByteBuf, Protocol5> STREAM_CODEC =
			StreamCodec.ofMember(Base::write, Protocol5::new);

		Protocol5() {
			super(5);
		}

		private Protocol5(ByteBuf input) {
			this();
			read(input);
		}

		@Override
		public boolean appliesTo(int protocol) {
			return protocol == 5;
		}
	}

	static final class Protocol47 extends Base {
		static final StreamCodec<ByteBuf, ByteBuf, Protocol47> STREAM_CODEC =
			StreamCodec.ofMember(Base::write, Protocol47::new);

		Protocol47() {
			super(47);
		}

		private Protocol47(ByteBuf input) {
			this();
			read(input);
		}

		@Override
		public boolean appliesTo(int protocol) {
			return protocol >= 47 && protocol < 107;
		}
	}

	static final class Protocol107 extends Base {
		static final StreamCodec<ByteBuf, ByteBuf, Protocol107> STREAM_CODEC =
			StreamCodec.ofMember(Base::write, Protocol107::new);

		Protocol107() {
			super(107);
		}

		private Protocol107(ByteBuf input) {
			this();
			read(input);
		}

		@Override
		public boolean appliesTo(int protocol) {
			return protocol >= 107 && protocol < 210;
		}
	}

	static final class Protocol210 extends Base {
		static final StreamCodec<ByteBuf, ByteBuf, Protocol210> STREAM_CODEC =
			StreamCodec.ofMember(Base::write, Protocol210::new);

		Protocol210() {
			super(210);
		}

		private Protocol210(ByteBuf input) {
			this();
			read(input);
		}

		@Override
		public boolean appliesTo(int protocol) {
			return protocol >= 210 && protocol < 315;
		}
	}

	static final class Protocol315 extends Base {
		static final StreamCodec<ByteBuf, ByteBuf, Protocol315> STREAM_CODEC =
			StreamCodec.ofMember(Base::write, Protocol315::new);

		Protocol315() {
			super(315);
		}

		private Protocol315(ByteBuf input) {
			this();
			read(input);
		}

		@Override
		public boolean appliesTo(int protocol) {
			return protocol >= 315 && protocol < 335;
		}
	}

	static final class Protocol335 extends Base {
		static final StreamCodec<ByteBuf, ByteBuf, Protocol335> STREAM_CODEC =
			StreamCodec.ofMember(Base::write, Protocol335::new);

		Protocol335() {
			super(335);
		}

		private Protocol335(ByteBuf input) {
			this();
			read(input);
		}

		@Override
		public boolean appliesTo(int protocol) {
			return protocol >= 335 && protocol < 393;
		}
	}

	static final class Protocol393 extends Base {
		static final StreamCodec<ByteBuf, ByteBuf, Protocol393> STREAM_CODEC =
			StreamCodec.ofMember(Base::write, Protocol393::new);

		Protocol393() {
			super(393);
		}

		private Protocol393(ByteBuf input) {
			this();
			read(input);
		}

		@Override
		public boolean appliesTo(int protocol) {
			return protocol >= 393 && protocol < 401;
		}
	}

	static final class Protocol401 extends Base {
		static final StreamCodec<ByteBuf, ByteBuf, Protocol401> STREAM_CODEC =
			StreamCodec.ofMember(Base::write, Protocol401::new);

		Protocol401() {
			super(401);
		}

		private Protocol401(ByteBuf input) {
			this();
			read(input);
		}

		@Override
		public boolean appliesTo(int protocol) {
			return protocol >= 401 && protocol < 477;
		}
	}

	static final class Protocol477 extends Base {
		static final StreamCodec<ByteBuf, ByteBuf, Protocol477> STREAM_CODEC =
			StreamCodec.ofMember(Base::write, Protocol477::new);

		Protocol477() {
			super(477);
		}

		private Protocol477(ByteBuf input) {
			this();
			read(input);
		}

		@Override
		public boolean appliesTo(int protocol) {
			return protocol >= 477 && protocol < 573;
		}
	}

	static final class Protocol573 extends Base {
		static final StreamCodec<ByteBuf, ByteBuf, Protocol573> STREAM_CODEC =
			StreamCodec.ofMember(Base::write, Protocol573::new);

		Protocol573() {
			super(573);
		}

		private Protocol573(ByteBuf input) {
			this();
			read(input);
		}

		@Override
		public boolean appliesTo(int protocol) {
			return protocol >= 573 && protocol < 735;
		}
	}

	static final class Protocol735 extends Base {
		static final StreamCodec<ByteBuf, ByteBuf, Protocol735> STREAM_CODEC =
			StreamCodec.ofMember(Base::write, Protocol735::new);

		Protocol735() {
			super(735);
		}

		private Protocol735(ByteBuf input) {
			this();
			read(input);
		}

		@Override
		public boolean appliesTo(int protocol) {
			return protocol >= 735 && protocol < 755;
		}
	}

	static final class Protocol755 extends Base {
		static final StreamCodec<ByteBuf, ByteBuf, Protocol755> STREAM_CODEC =
			StreamCodec.ofMember(Base::write, Protocol755::new);

		Protocol755() {
			super(755);
		}

		private Protocol755(ByteBuf input) {
			this();
			read(input);
		}

		@Override
		public boolean appliesTo(int protocol) {
			return protocol >= 755 && protocol < 759;
		}
	}

	static final class Protocol759 extends Base {
		static final StreamCodec<ByteBuf, ByteBuf, Protocol759> STREAM_CODEC =
			StreamCodec.ofMember(Base::write, Protocol759::new);

		Protocol759() {
			super(759);
		}

		private Protocol759(ByteBuf input) {
			this();
			read(input);
		}

		@Override
		public boolean appliesTo(int protocol) {
			return protocol >= 759 && protocol < 761;
		}
	}

	static final class Protocol761 extends Base {
		static final StreamCodec<ByteBuf, ByteBuf, Protocol761> STREAM_CODEC =
			StreamCodec.ofMember(Base::write, Protocol761::new);

		Protocol761() {
			super(761);
		}

		private Protocol761(ByteBuf input) {
			this();
			read(input);
		}

		@Override
		public boolean appliesTo(int protocol) {
			return protocol == 761;
		}
	}

	static final class Protocol762 extends Base {
		static final StreamCodec<ByteBuf, ByteBuf, Protocol762> STREAM_CODEC =
			StreamCodec.ofMember(Base::write, Protocol762::new);

		Protocol762() {
			super(762);
		}

		private Protocol762(ByteBuf input) {
			this();
			read(input);
		}

		@Override
		public boolean appliesTo(int protocol) {
			return protocol == 762;
		}
	}

	static final class Protocol763 extends Base {
		static final StreamCodec<ByteBuf, ByteBuf, Protocol763> STREAM_CODEC =
			StreamCodec.ofMember(Base::write, Protocol763::new);

		Protocol763() {
			super(763);
		}

		private Protocol763(ByteBuf input) {
			this();
			read(input);
		}

		@Override
		public boolean appliesTo(int protocol) {
			return protocol >= 763 && protocol < 765;
		}
	}

	static final class Protocol765 extends Base {
		static final StreamCodec<ByteBuf, ByteBuf, Protocol765> STREAM_CODEC =
			StreamCodec.ofMember(Base::write, Protocol765::new);

		Protocol765() {
			super(765);
		}

		private Protocol765(ByteBuf input) {
			this();
			read(input);
		}

		@Override
		public boolean appliesTo(int protocol) {
			return protocol == 765;
		}
	}

	static final class Protocol766 extends Base {
		static final StreamCodec<ByteBuf, ByteBuf, Protocol766> STREAM_CODEC =
			StreamCodec.ofMember(Base::write, Protocol766::new);

		Protocol766() {
			super(766);
		}

		private Protocol766(ByteBuf input) {
			this();
			read(input);
		}

		@Override
		public boolean appliesTo(int protocol) {
			return protocol >= 766 && protocol < 768;
		}
	}

	static final class Protocol768 extends Base {
		static final StreamCodec<ByteBuf, ByteBuf, Protocol768> STREAM_CODEC =
			StreamCodec.ofMember(Base::write, Protocol768::new);

		Protocol768() {
			super(768);
		}

		private Protocol768(ByteBuf input) {
			this();
			read(input);
		}

		@Override
		public boolean appliesTo(int protocol) {
			return protocol == 768;
		}
	}

	static final class Protocol769 extends Base {
		static final StreamCodec<ByteBuf, ByteBuf, Protocol769> STREAM_CODEC =
			StreamCodec.ofMember(Base::write, Protocol769::new);

		Protocol769() {
			super(769);
		}

		private Protocol769(ByteBuf input) {
			this();
			read(input);
		}

		@Override
		public boolean appliesTo(int protocol) {
			return protocol == 769;
		}
	}

	static final class Protocol770 extends Base {
		static final StreamCodec<ByteBuf, ByteBuf, Protocol770> STREAM_CODEC =
			StreamCodec.ofMember(Base::write, Protocol770::new);

		Protocol770() {
			super(770);
		}

		private Protocol770(ByteBuf input) {
			this();
			read(input);
		}

		@Override
		public boolean appliesTo(int protocol) {
			return protocol == 770;
		}
	}

	static final class Protocol771 extends Base {
		static final StreamCodec<ByteBuf, ByteBuf, Protocol771> STREAM_CODEC =
			StreamCodec.ofMember(Base::write, Protocol771::new);

		Protocol771() {
			super(771);
		}

		private Protocol771(ByteBuf input) {
			this();
			read(input);
		}

		@Override
		public boolean appliesTo(int protocol) {
			return protocol >= 771 && protocol < 773;
		}
	}

	static final class Protocol773 extends Base {
		static final StreamCodec<ByteBuf, ByteBuf, Protocol773> STREAM_CODEC =
			StreamCodec.ofMember(Base::write, Protocol773::new);

		Protocol773() {
			super(773);
		}

		private Protocol773(ByteBuf input) {
			this();
			read(input);
		}

		@Override
		public boolean appliesTo(int protocol) {
			return protocol >= 773 && protocol < 775;
		}
	}

	static final class Protocol775 extends Base {
		static final StreamCodec<ByteBuf, ByteBuf, Protocol775> STREAM_CODEC =
			StreamCodec.ofMember(Base::write, Protocol775::new);

		Protocol775() {
			super(775);
		}

		private Protocol775(ByteBuf input) {
			this();
			read(input);
		}

		@Override
		public boolean appliesTo(int protocol) {
			return protocol == 775;
		}
	}

	static final class Protocol776 extends Base {
		static final StreamCodec<ByteBuf, ByteBuf, Protocol776> STREAM_CODEC =
			StreamCodec.ofMember(Base::write, Protocol776::new);

		Protocol776() {
			super(776);
		}

		private Protocol776(ByteBuf input) {
			this();
			read(input);
		}

		@Override
		public boolean appliesTo(int protocol) {
			return protocol == 776;
		}
	}

	static final class Protocol777 extends Base {
		static final StreamCodec<ByteBuf, ByteBuf, Protocol777> STREAM_CODEC =
			StreamCodec.ofMember(Base::write, Protocol777::new);

		Protocol777() {
			super(777);
		}

		private Protocol777(ByteBuf input) {
			this();
			read(input);
		}

		@Override
		public boolean appliesTo(int protocol) {
			return protocol == 777;
		}
	}

	static final class Protocol778 extends Base {
		static final StreamCodec<ByteBuf, ByteBuf, Protocol778> STREAM_CODEC =
			StreamCodec.ofMember(Base::write, Protocol778::new);

		Protocol778() {
			super(778);
		}

		private Protocol778(ByteBuf input) {
			this();
			read(input);
		}

		@Override
		public boolean appliesTo(int protocol) {
			return protocol >= 778;
		}
	}
}
