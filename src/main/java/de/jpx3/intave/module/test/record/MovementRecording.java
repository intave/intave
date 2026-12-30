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

package de.jpx3.intave.module.test.record;

import com.google.common.collect.Maps;
import de.jpx3.intave.annotate.Nullable;
import de.jpx3.intave.block.fluid.Fluid;
import de.jpx3.intave.block.shape.BlockShape;
import de.jpx3.intave.block.state.BlockState;
import de.jpx3.intave.block.type.Material;
import de.jpx3.intave.block.view.BlockView;
import de.jpx3.intave.block.view.MockFullBlockStaticPlane;
import de.jpx3.intave.check.movement.environment.Pose;
import de.jpx3.intave.check.movement.update.MotionUpdateMode;
import de.jpx3.intave.codec.ByteBufStreamCodecs;
import de.jpx3.intave.codec.StreamCodec;
import de.jpx3.intave.codec.smart.SmartCodecDecodeResult;
import de.jpx3.intave.module.test.record.action.Action;
import de.jpx3.intave.module.test.record.action.AttackReduction;
import de.jpx3.intave.module.test.record.action.MotionChange;
import de.jpx3.intave.module.test.record.action.ReceiveVelocity;
import de.jpx3.intave.module.tracker.entity.Entity;
import de.jpx3.intave.packet.contract.immutable.PlayerMovement;
import de.jpx3.intave.player.attribute.Attribute;
import de.jpx3.intave.resource.Resource;
import de.jpx3.intave.share.*;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.meta.MovementMetadata;
import de.jpx3.intave.version.MinecraftVersion;
import de.jpx3.intave.version.MinecraftVersions;
import de.jpx3.intave.version.ProtocolVersions;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.util.*;
import java.util.concurrent.ThreadLocalRandom;
import java.util.zip.InflaterInputStream;

import static de.jpx3.intave.share.ClientMath.floor;

public final class MovementRecording {
	private static final double BLOCK_CAPTURE_RADIUS = 6.0D;
	private static final int GEYSER_CAPTURE_DEPTH = 24;
	private static final StreamCodec<ByteBuf, ByteBuf, Map<Material, Map<Integer, BlockShape>>> COLLISION_SHAPES_CODEC = ByteBufStreamCodecs.mapCodec(Material.STREAM_CODEC, ByteBufStreamCodecs.mapCodec(ByteBufStreamCodecs.INTEGER, BlockShape.STREAM_CODEC));

	private static final StreamCodec<ByteBuf, ByteBuf, Map<Material, Map<Integer, Fluid>>> FLUIDS_CODEC = ByteBufStreamCodecs.mapCodec(Material.STREAM_CODEC, ByteBufStreamCodecs.mapCodec(ByteBufStreamCodecs.INTEGER, Fluid.STREAM_CODEC));
	private static final StreamCodec<ByteBuf, ByteBuf, Map<Material, Map<Integer, Map<String, Comparable<?>>>>> BLOCK_STATES_CODEC =
		ByteBufStreamCodecs.mapCodec(Material.STREAM_CODEC, ByteBufStreamCodecs.mapCodec(ByteBufStreamCodecs.INTEGER, BlockState.NAMED_PROPERTIES_CODEC));
	private static final StreamCodec<ByteBuf, ByteBuf, Map<String, Attribute>> ATTRIBUTES_CODEC = ByteBufStreamCodecs.mapCodec(ByteBufStreamCodecs.STRING, Attribute.STREAM_CODEC);
	private static final StreamCodec<ByteBuf, ByteBuf, List<Map<String, Attribute>>> FRAME_ATTRIBUTES_CODEC = ByteBufStreamCodecs.listCodecOf(ATTRIBUTES_CODEC);

	public static final StreamCodec<ByteBuf, ByteBuf, MovementRecording> STREAM_CODEC =
		ByteBufStreamCodecs.<MovementRecording>smartCodec()
			.field("internalId", ByteBufStreamCodecs.UUID, MovementRecording::internalId)
			.field("clientProtocolVersion", ByteBufStreamCodecs.INTEGER, MovementRecording::clientProtocolVersion, 47)
			.field("serverVersion", MinecraftVersion.STREAM_CODEC, MovementRecording::serverVersion, MinecraftVersions.VER1_21_4)
			.field("frames", MoveFrame.LIST_STREAM_CODEC, MovementRecording::frames)
			.field("frameAttributes", FRAME_ATTRIBUTES_CODEC, recording -> recording.frameAttributes, Collections.emptyList())
			.field("actions", Action.LIST_STREAM_CODEC, MovementRecording::actions, Collections.emptyList())
			.field("collisionShapes", COLLISION_SHAPES_CODEC, MovementRecording::collisionShapes, Collections.emptyMap())
			.field("fluids", FLUIDS_CODEC, MovementRecording::fluids, Collections.emptyMap())
			.field("blockStates", BLOCK_STATES_CODEC, MovementRecording::stateProperties, Collections.emptyMap())
			.field("packetDrivenItemUse", ByteBufStreamCodecs.BOOLEAN, MovementRecording::packetDrivenItemUse, false)
			.field("clientWireMovement", ByteBufStreamCodecs.BOOLEAN, MovementRecording::clientWireMovement, false)
			.field("tracksAttackCooldownResets", ByteBufStreamCodecs.BOOLEAN, recording -> recording.tracksAttackCooldownResets, false)
			.build(MovementRecording::decode);

	private final UUID internalId;
	private final int clientProtocolVersion;
	private final MinecraftVersion serverVersion;
	private final List<Action> actions = new LinkedList<>();
	private final List<MoveFrame> frames = new LinkedList<>();
	private final List<Map<String, Attribute>> frameAttributes = new LinkedList<>();
	private final Long2ObjectMap<BlockState> lastRecordedStates = new Long2ObjectOpenHashMap<>();
	private final Map<VelocityToken, VelocityInterval> velocities = new LinkedHashMap<>();
	private final Map<Material, Map<Integer, BlockShape>> collisionShapes = new HashMap<>();
	private final Map<Material, Map<Integer, Fluid>> fluids = new HashMap<>();
	private final Map<Material, Map<Integer, BlockState>> blockStates = new HashMap<>();
	private final boolean packetDrivenItemUse;
	private final boolean clientWireMovement;
	private final boolean tracksAttackCooldownResets;
	private final Set<BlockState> recordedMetadata = Collections.newSetFromMap(new IdentityHashMap<>());
	private @Nullable Entity pendingRiderLook;
	private @Nullable Entity jumpingVehicle;
	private @Nullable Integer jumpCharge;

	private MovementRecording(
		UUID internalId, int clientProtocolVersion, MinecraftVersion serverVersion,
		boolean packetDrivenItemUse, boolean clientWireMovement, boolean tracksAttackCooldownResets
	) {
		this.internalId = Objects.requireNonNull(internalId, "internalId cannot be null");
		this.clientProtocolVersion = clientProtocolVersion;
		this.serverVersion = Objects.requireNonNull(serverVersion, "serverVersion cannot be null");
		this.packetDrivenItemUse = packetDrivenItemUse;
		this.clientWireMovement = clientWireMovement;
		this.tracksAttackCooldownResets = tracksAttackCooldownResets;
	}

	private static MovementRecording decode(SmartCodecDecodeResult fields) {
		MovementRecording recording = new MovementRecording(
			fields.getOrDefault("internalId", null), fields.integerValue("clientProtocolVersion"), fields.getOrDefault("serverVersion", null),
			fields.booleanValue("packetDrivenItemUse"), fields.booleanValue("clientWireMovement"), fields.booleanValue("tracksAttackCooldownResets")
		);
		recording.frames.addAll(fields.getOrDefault("frames", Collections.emptyList()));
		recording.frameAttributes.addAll(fields.getOrDefault("frameAttributes", Collections.emptyList()));
		recording.actions.addAll(fields.getOrDefault("actions", Collections.emptyList()));
		recording.collisionShapes.putAll(fields.getOrDefault("collisionShapes", Collections.emptyMap()));
		recording.fluids.putAll(fields.getOrDefault("fluids", Collections.emptyMap()));
		Map<Material, Map<Integer, Map<String, Comparable<?>>>> states = fields.getOrDefault("blockStates", Collections.emptyMap());
		byte[] legacy = fields.unknownFields().get("blockVariants");
		if (legacy != null && states.isEmpty()) {
			recording.readLegacyBlockStates(legacy);
		} else {
			states.forEach((type, entries) -> entries.forEach((index, properties) -> recording.restoreBlockState(type, index, properties)));
		}
		return recording;
	}

	private Map<Material, Map<Integer, Map<String, Comparable<?>>>> stateProperties() {
		return Maps.transformValues(blockStates, states -> Maps.transformValues(states, BlockState::namedProperties));
	}

	// Old PTR files nested a tagged value and a redundant server index inside each material/index entry.
	private void readLegacyBlockStates(byte[] data) {
		ByteBuf input = Unpooled.wrappedBuffer(data);
		try {
			int materials = legacyMapSize(input);
			for (int i = 0; i < materials; i++) {
				Material type = Material.STREAM_CODEC.decode(input);
				int states = legacyMapSize(input);
				for (int j = 0; j < states; j++) {
					int index = input.readInt();
					int tag = input.readUnsignedByte();
					if (tag == 0) {
						restoreBlockState(type, index, Collections.emptyMap());
					} else if (tag == 1) {
						input.skipBytes(Integer.BYTES);
						restoreBlockState(type, index, BlockState.NAMED_PROPERTIES_CODEC.decode(input));
					} else {
						throw new IllegalArgumentException("Unknown legacy block state tag " + tag);
					}
				}
			}
			if (input.isReadable()) {
				throw new IllegalArgumentException("Trailing legacy block state data");
			}
		} finally {
			input.release();
		}
	}

	private static int legacyMapSize(ByteBuf input) {
		int size = input.readInt();
		if (size < 0 || size > 8192) {
			throw new IllegalArgumentException("Invalid legacy block state map size " + size);
		}
		return size;
	}

	private void appendFrame(MoveFrame frame) {
		finishVehicleTick();
		frames.add(frame);
	}

	public void recordRidingJump(Entity vehicle, int charge) {
		jumpingVehicle = vehicle;
		jumpCharge = charge;
	}

	/**
	 * LOOK is sent even for passive passengers. Keep it as a complete frame unless a
	 * VEHICLE_MOVE for this very mount follows, in which case both belong to one tick.
	 */
	public void recordMountedMovement(User user, PlayerMovement packet) {
		MovementMetadata movement = user.meta().movement();
		Entity vehicle = movement.vehicle();
		if (vehicle == null) return;
		if (packet.isVehicleMove() && pendingRiderLook == vehicle) {
			MoveFrame look = frames.get(frames.size() - 1);
			frames.set(frames.size() - 1, look.withVehicle(packet.position().immutable(), look.input(),
				packet.onGround(), look.vehicle().withMovement(packet.rotation())));
			finishVehicleTick();
			return;
		}

		boolean driving = packet.isVehicleMove();
		VehicleFrame ride = VehicleFrame.capture(user, vehicle, driving ? null : packet.onGround(),
			jumpingVehicle == vehicle ? jumpCharge : null);
		// A recording can start between LOOK and VEHICLE_MOVE.
		if (driving) ride = ride.withMovement(packet.rotation());
		Position position = driving ? packet.position().immutable() : vehicle.position.toPosition();
		Rotation view = driving ? movement.rotation() : packet.rotation();
		Input input = user.meta().protocol().sendsInputs() ? movement.input : Input.partialFrom(movement);
		if (driving && movement.legacyVehicleKeyInput) {
			input = input.withKeysSetTo(movement.legacyVehicleForwardKey, movement.legacyVehicleStrafeKey,
				movement.clientPressedJump, input.sneakKey(), input.sprintKey());
		}
		Map<BlockPosition, BlockStateKey> delta = nearbyBlockDelta(user.blocks(), movement.boundingBox(), position);
		appendFrame(new MoveFrame(position, view.copy(), delta, input, movement.gliding, movement.pose(),
			MovementFrameState.capture(user), driving ? packet.onGround() : null, ride));
		frameAttributes.add(new HashMap<>(user.meta().abilities().attributeSnapshot()));
		if (!driving) pendingRiderLook = vehicle;
	}

	/** Pre-1.21.2 steering arrives after LOOK, including when there is no vehicle move. */
	public void recordSteering(Entity vehicle, float forward, float strafe, boolean jumping, boolean dismounting) {
		if (pendingRiderLook != vehicle) return;
		MoveFrame look = frames.get(frames.size() - 1);
		Input input = look.input().withKeysSetTo(forward, strafe, jumping, dismounting, look.input().sprintKey());
		frames.set(frames.size() - 1, look.withVehicle(look.moveTo(), input, null,
			look.vehicle().withSteering(forward, strafe)));
	}

	public void finishVehicleTick() {
		pendingRiderLook = null;
		jumpingVehicle = null;
		jumpCharge = null;
	}

	public void insertFrame(BoundingBox boundingBox, Input input, @Nullable Position position, @Nullable Rotation rotation, BlockView blockView, boolean gliding) {
		insertFrame(boundingBox, input, position, rotation, blockView, Collections.emptyMap(), gliding, null);
	}

	public void insertFrame(BoundingBox boundingBox, Input input, @Nullable Position position, @Nullable Rotation rotation, BlockView blockView, Map<String, Attribute> attributes, boolean gliding, @Nullable Pose physicalPose) {
		Map<BlockPosition, BlockStateKey> dirtyBlocks = nearbyBlockDelta(blockView, boundingBox, position);
		appendFrame(new MoveFrame(position, rotation, dirtyBlocks, input, gliding, physicalPose));
		frameAttributes.add(new HashMap<>(attributes));
	}

	public void insertFrame(
		BoundingBox boundingBox,
		Input input,
		@Nullable Position position,
		@Nullable Rotation rotation,
		BlockView blockView,
		Map<String, Attribute> attributes,
		boolean gliding,
		@Nullable Pose physicalPose,
		MovementFrameState frameState
	) {
		insertFrame(
			boundingBox, input, position, rotation, blockView, attributes,
			gliding, physicalPose, frameState, null
		);
	}

	public void insertFrame(
		BoundingBox boundingBox,
		Input input,
		@Nullable Position position,
		@Nullable Rotation rotation,
		BlockView blockView,
		Map<String, Attribute> attributes,
		boolean gliding,
		@Nullable Pose physicalPose,
		MovementFrameState frameState,
		@Nullable Boolean clientOnGround
	) {
		Map<BlockPosition, BlockStateKey> dirtyBlocks = nearbyBlockDelta(blockView, boundingBox, position);
		appendFrame(new MoveFrame(
			position, rotation, dirtyBlocks, input, gliding, physicalPose,
			Objects.requireNonNull(frameState, "frameState"), clientOnGround
		));
		frameAttributes.add(new HashMap<>(attributes));
	}

	public synchronized void insertAction(Action action) {
		actions.add(action);
	}

	/** Records one reduction before the movement frame that will be appended next. */
	public synchronized void recordAttackReduction(
		boolean lastActiveInTick, boolean mandatory
	) {
		long tick = ticks();
		actions.add(new AttackReduction(
			lastActiveInTick,
			mandatory,
			TickRange.betweenExclusive(tick, tick + 1)
		));
	}

	/**
	 * Starts a velocity acknowledgement interval at the current recording tick.
	 *
	 * <p>The interval remains open until acknowledged or clipped to the final frame when saving.
	 */
	public synchronized VelocityToken beginVelocity(Motion motion) {
		return beginVelocity(motion, null);
	}

	public synchronized VelocityToken beginVelocity(Motion motion, @Nullable MotionUpdateMode vehicleMode) {
		VelocityToken token = new VelocityToken();
		velocities.put(token, new VelocityInterval(motion.copy(), ticks(), vehicleMode));
		return token;
	}

	/**
	 * Completes a native velocity interval using the recorder's historical inclusive end tick.
	 */
	public synchronized void completeVelocity(@Nullable VelocityToken token) {
		if (token == null) {
			return;
		}
		VelocityInterval velocity = velocities.get(token);
		if (velocity != null && velocity.endExclusive == null) {
			velocity.endExclusive = ticks() + 1;
		}
	}

	/**
	 * Converts native velocity intervals into serialized PTR actions.
	 *
	 * <p>Call this only after the recording has been detached from live capture. Open intervals are
	 * clipped to the final recorded frame; completed intervals retain the existing inclusive-end
	 * behavior where that tick exists in this recording.
	 */
	public synchronized void materializeVelocities() {
		long recordingEnd = ticks();
		for (VelocityInterval velocity : velocities.values()) {
			long endExclusive = velocity.endExclusive == null ? recordingEnd : Math.min(velocity.endExclusive, recordingEnd);
			long startInclusive = Math.max(0, velocity.startInclusive);
			if (startInclusive >= endExclusive) {
				continue;
			}
			TickRange interval = TickRange.betweenExclusive(startInclusive, endExclusive);
			if (velocity.vehicleMode == null) {
				actions.add(new ReceiveVelocity(velocity.motion.copy(), interval));
			} else {
				actions.add(new MotionChange(velocity.motion.copy(), velocity.vehicleMode, true, interval));
			}
		}
		velocities.clear();
	}

	public long ticks() {
		return frames.size();
	}

	public boolean firstPositionHasBeenSent() {
		for (MoveFrame frame : frames) {
			if (frame.moveTo() != null) {
				return true;
			}
		}
		return false;
	}

	public boolean firstRotationHasBeenSent() {
		for (MoveFrame frame : frames) {
			if (frame.rotateTo() != null) {
				return true;
			}
		}
		return false;
	}

	public void clear() {
		finishVehicleTick();
		frames.clear();
		frameAttributes.clear();
		actions.clear();
		lastRecordedStates.clear();
		velocities.clear();
		collisionShapes.clear();
		fluids.clear();
		blockStates.clear();
		recordedMetadata.clear();
	}

	private Map<BlockPosition, BlockStateKey> nearbyBlockDelta(BlockView blockView, BoundingBox boundingBox, @Nullable Position position) {
		if (position == null) {
			return Collections.emptyMap();
		}

		Map<BlockPosition, BlockStateKey> delta = new HashMap<>();
		int minX = floor(boundingBox.minX - BLOCK_CAPTURE_RADIUS);
		int minY = floor(boundingBox.minY - BLOCK_CAPTURE_RADIUS);
		int minZ = floor(boundingBox.minZ - BLOCK_CAPTURE_RADIUS);
		int maxX = floor(boundingBox.maxX + BLOCK_CAPTURE_RADIUS);
		int maxY = floor(boundingBox.maxY + BLOCK_CAPTURE_RADIUS);
		int maxZ = floor(boundingBox.maxZ + BLOCK_CAPTURE_RADIUS);
		captureBlocks(blockView, delta, minX, minY, minZ, maxX, maxY, maxZ);

		int geyserMinX = floor(boundingBox.minX);
		int geyserMinY = floor(boundingBox.minY) - GEYSER_CAPTURE_DEPTH;
		int geyserMinZ = floor(boundingBox.minZ);
		int geyserMaxX = (int) Math.ceil(boundingBox.maxX) - 1;
		int geyserMaxZ = (int) Math.ceil(boundingBox.maxZ) - 1;
		captureBlocks(
			blockView, delta,
			geyserMinX, geyserMinY, geyserMinZ,
			geyserMaxX, minY - 1, geyserMaxZ
		);
		return delta;
	}

	private void captureBlocks(
		BlockView blockView,
		Map<BlockPosition, BlockStateKey> delta,
		int minX,
		int minY,
		int minZ,
		int maxX,
		int maxY,
		int maxZ
	) {
		for (int x = minX; x <= maxX; x++) {
			for (int y = minY; y <= maxY; y++) {
				for (int z = minZ; z <= maxZ; z++) {
					captureBlock(blockView, delta, x, y, z);
				}
			}
		}
	}

	private void captureBlock(BlockView blockView, Map<BlockPosition, BlockStateKey> delta, int x, int y, int z) {
		BlockState state = blockView.stateAt(x, y, z);
		Material type = state.material();
		int index = state.indexInBlock();
		long blockKey = MutableBlockPosition.asLong(x, y, z);
		BlockState previous = type == Material.AIR ? lastRecordedStates.remove(blockKey) : lastRecordedStates.put(blockKey, state);
		if (state != previous && (previous != null || type != Material.AIR)) {
			delta.put(new BlockPosition(x, y, z), BlockStateKey.of(type, index));
		}
		if (!recordedMetadata.add(state)) {
			return;
		}

		collisionShapes.computeIfAbsent(type, ignored -> new HashMap<>())
			.computeIfAbsent(index, ignored -> blockView.collisionShapeAt(state, x, y, z).toLocalSpace(x, y, z));
		fluids.computeIfAbsent(type, ignored -> new HashMap<>())
			.computeIfAbsent(index, ignored -> blockView.fluidAt(x, y, z));
		if (type != Material.AIR) {
			recordBlockState(state);
		}
	}

	public UUID internalId() {
		return internalId;
	}

	public int clientProtocolVersion() {
		return clientProtocolVersion;
	}

	public MinecraftVersion serverVersion() {
		return serverVersion;
	}

	public Map<Material, Map<Integer, BlockShape>> collisionShapes() {
		return collisionShapes;
	}

	public List<Action> actions() {
		return actions;
	}

	public List<Action> actionsForReplay() {
		if (tracksAttackCooldownResets || clientProtocolVersion < ProtocolVersions.VER_1_9) {
			return actions;
		}
		List<Action> replay = new ArrayList<>(actions);
		replay.replaceAll(this::legacyActionForReplay);
		return replay;
	}

	private Action legacyActionForReplay(Action action) {
		if (!(action instanceof AttackReduction)) return action;
		AttackReduction reduction = (AttackReduction) action;
		long tick = reduction.tickRange().start();
		if (!reduction.mandatory() || !reduction.lastActiveInTick() || tick < 0 || tick >= frames.size()) {
			return action;
		}
		// Older recorders could infer a charged first hit without seeing a preceding cooldown reset.
		// Their item-knockback reductions were independent of charge.
		MovementFrameState state = frames.get((int) tick).movementState();
		if (state == null || state.inventory().hasHeldKnockback()) return action;
		return new AttackReduction(true, false, reduction.tickRange());
	}

	public List<MoveFrame> frames() {
		return frames;
	}

	public Map<String, Attribute> attributesForFrame(int frame) {
		if (frame < 0 || frame >= frameAttributes.size()) {
			return Collections.emptyMap();
		}
		return new HashMap<>(frameAttributes.get(frame));
	}

	public Map<Material, Map<Integer, Fluid>> fluids() {
		return fluids;
	}

	public void recordBlockState(BlockState state) {
		blockStates.computeIfAbsent(state.material(), ignored -> new HashMap<>()).putIfAbsent(state.indexInBlock(), state);
	}

	// A frame's index belongs to the recording. Only the named properties identify the state across registries.
	private void restoreBlockState(Material type, int index, Map<String, Comparable<?>> properties) {
		BlockState state = BlockState.fromProperties(type, clientProtocolVersion, properties);
		blockStates.computeIfAbsent(type, ignored -> new HashMap<>()).put(index, state);
	}

	public BlockState blockState(BlockStateKey key) {
		BlockState state = blockStates.getOrDefault(key.type(), Collections.emptyMap()).get(key.stateIndex());
		return state == null ? BlockState.fromProperties(key.type(), clientProtocolVersion, Collections.emptyMap()) : state;
	}

	public boolean clientWireMovement() {
		return clientWireMovement;
	}

	public boolean packetDrivenItemUse() {
		return packetDrivenItemUse;
	}

	@Override
	public String toString() {
		return "MovementRecording{" + "internalId=" + internalId + ", clientProtocolVersion=" + clientProtocolVersion + ", serverVersion='" + serverVersion + '\'' + ", frames=" + frames + ", actions=" + actions + ", collisionShapes=" + collisionShapes + ", fluids=" + fluids + ", blockStates=" + blockStates + ", packetDrivenItemUse=" + packetDrivenItemUse + '}';
	}

	@Override
	public boolean equals(Object obj) {
		if (this == obj) return true;
		if (obj == null || getClass() != obj.getClass()) return false;
		MovementRecording that = (MovementRecording) obj;
		return Objects.equals(internalId, that.internalId) && clientProtocolVersion == that.clientProtocolVersion && clientWireMovement == that.clientWireMovement && tracksAttackCooldownResets == that.tracksAttackCooldownResets && packetDrivenItemUse == that.packetDrivenItemUse && Objects.equals(serverVersion, that.serverVersion) && Objects.equals(frames, that.frames) && frameAttributesEqual(frameAttributes, that.frameAttributes) && Objects.equals(collisionShapes, that.collisionShapes) && Objects.equals(actions, that.actions) && Objects.equals(fluids, that.fluids) && Objects.equals(blockStates, that.blockStates);
	}

	@Override
	public int hashCode() {
		return Objects.hash(internalId, clientProtocolVersion, serverVersion);
	}

	private static boolean frameAttributesEqual(List<Map<String, Attribute>> first, List<Map<String, Attribute>> second) {
		int size = Math.max(first.size(), second.size());
		for (int i = 0; i < size; i++) {
			Map<String, Attribute> firstFrame = i < first.size() ? first.get(i) : Collections.emptyMap();
			Map<String, Attribute> secondFrame = i < second.size() ? second.get(i) : Collections.emptyMap();
			if (!firstFrame.equals(secondFrame)) {
				return false;
			}
		}
		return true;
	}

	public int frameCount() {
		return frames.size();
	}

	public static MovementRecording create() {
		return create(47, MinecraftVersions.VER1_21_4);
	}

	public static MovementRecording createFor(User user) {
		return create(user.protocolVersion(), MinecraftVersion.current());
	}

	public static MovementRecording create(int clientProtocolVersion, MinecraftVersion serverVersion) {
		return new MovementRecording(UUID.randomUUID(), clientProtocolVersion, serverVersion, true, true, true);
	}

	public static MovementRecording loadFrom(Resource resource) throws RuntimeException {
		ByteArrayOutputStream baos = new ByteArrayOutputStream();
		byte[] buffer = new byte[8192];
		try (InputStream read = new InflaterInputStream(resource.read())) {
			int readBytes;
			while ((readBytes = read.read(buffer)) != -1) {
				baos.write(buffer, 0, readBytes);
			}
		} catch (Exception e) {
			throw new RuntimeException("Failed to read movement recording from resource: " + resource, e);
		}

		ByteBuf byteBuf = Unpooled.wrappedBuffer(baos.toByteArray());
		try {
			return STREAM_CODEC.decode(byteBuf);
		} catch (Exception e) {
			throw new RuntimeException("Failed to decode movement recording from resource: " + resource, e);
		} finally {
			byteBuf.release();
		}
	}

	public static MovementRecording random() {
		MovementRecording movementRecording = MovementRecording.create();
		MockFullBlockStaticPlane blockView = new MockFullBlockStaticPlane();
		for (int i = 0; i < 400; i++) {
			movementRecording.insertFrame(BoundingBox.empty(), Input.random(), ThreadLocalRandom.current().nextBoolean() ? Position.immutableRandom() : null, ThreadLocalRandom.current().nextBoolean() ? Rotation.zero() : null, blockView, ThreadLocalRandom.current().nextBoolean());
		}
		return movementRecording;
	}

	public static final class VelocityToken {
		private VelocityToken() {
		}
	}

	private static final class VelocityInterval {
		private final Motion motion;
		private final long startInclusive;
		private final @Nullable MotionUpdateMode vehicleMode;
		private Long endExclusive;

		private VelocityInterval(Motion motion, long startInclusive, @Nullable MotionUpdateMode vehicleMode) {
			this.vehicleMode = vehicleMode;
			this.motion = motion;
			this.startInclusive = startInclusive;
		}
	}
}
