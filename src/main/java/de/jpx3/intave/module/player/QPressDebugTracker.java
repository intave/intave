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

package de.jpx3.intave.module.player;

import de.jpx3.intave.IntaveControl;
import de.jpx3.intave.IntavePlugin;
import de.jpx3.intave.block.state.BlockState;
import de.jpx3.intave.executor.Synchronizer;
import de.jpx3.intave.math.MathHelper;
import de.jpx3.intave.module.Module;
import de.jpx3.intave.module.Modules;
import de.jpx3.intave.module.linker.packetperfect.OnReceive;
import de.jpx3.intave.module.tracker.player.PacketLogging;
import de.jpx3.intave.packet.ListenerPriority;
import de.jpx3.intave.packet.PacketSender;
import de.jpx3.intave.packet.contract.PacketType;
import de.jpx3.intave.packet.contract.immutable.BlockDigPacket;
import de.jpx3.intave.packet.contract.immutable.EntityVelocityPacket;
import de.jpx3.intave.packet.contract.mutable.MutableEntityVelocityPacket;
import de.jpx3.intave.packet.contract.mutable.MutableExplosionPacket;
import de.jpx3.intave.packet.wire.WirePackets;
import de.jpx3.intave.packet.wire.entity.AddEntityMotionWirePacket;
import de.jpx3.intave.share.Motion;
import de.jpx3.intave.share.Position;
import de.jpx3.intave.share.Rotation;
import de.jpx3.intave.user.MessageChannel;
import de.jpx3.intave.user.User;
import de.jpx3.intave.user.UserRepository;
import de.jpx3.intave.world.WorldHeight;
import org.bukkit.ChatColor;
import org.bukkit.Location;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;

import static de.jpx3.intave.item.EquipmentSlot.MAIN_HAND;
import static de.jpx3.intave.share.PlayerDigAction.DROP_ITEM;

public final class QPressDebugTracker extends Module {
	@OnReceive(priority = ListenerPriority.LATER)
	public void clientClickUpdate(User user, BlockDigPacket packet) {
		Player player = user.player();
		if (packet.hasAction() && packet.action() == DROP_ITEM && user.meta().inventory().isKnownEmpty(MAIN_HAND)) {
			if (IntaveControl.TELEPORT_FAR_AWAY_ON_Q_PRESS) {
				teleportToRandomChunk(user, player);
			}

			if (IntaveControl.TELEPORT_UP_ON_Q_PRESS) {
				Synchronizer.synchronize(user, () -> user.teleportRelative(
					new Position(0, 4, 0)
				));
			}

			if (IntaveControl.GIVE_VELOCITY_ON_Q_PRESS) {
				Synchronizer.synchronize(user, () -> {
					Motion randomVelocity = lookDirection(player.getLocation());
					randomVelocity.setMotionY(0.4);
					sendVelocityPacket(user, randomVelocity);
					player.setFallDistance(0.0f);
					if (user.receives(MessageChannel.DEBUG_TELEPORT)) {
						user.sendMessage(IntavePlugin.prefix() + "Set random velocity " + randomVelocity.motionX() + " " + randomVelocity.motionY() + " " + randomVelocity.motionZ() + " as " + ChatColor.RED + " it was command-requested");
					}
				});
			}

			if (IntaveControl.EXTREME_VELOCITY_ON_Q_PRESS) {
				Synchronizer.synchronize(user, () -> {
					Motion extremeVelocity = lookDirection(player.getLocation()).normalize().multiply(8.0);
					sendVelocityPacket(user, extremeVelocity);
					player.setFallDistance(0.0f);
					if (user.receives(MessageChannel.DEBUG_TELEPORT)) {
						user.sendMessage(IntavePlugin.prefix() + "Requested extreme velocity " + extremeVelocity.motionX() + " " + extremeVelocity.motionY() + " " + extremeVelocity.motionZ() + " as " + ChatColor.RED + " it was command-requested");
					}
				});
			}
		}
	}

	private void teleportToRandomChunk(User user, Player player) {
		long epoch = user.world().epoch();
		List<Long> chunks = new ArrayList<>(user.world().loadedChunkKeys());
		if (chunks.isEmpty()) {
			return;
		}
		ThreadLocalRandom random = ThreadLocalRandom.current();
		long chunk = chunks.get(random.nextInt(chunks.size()));
		int x = ((int) chunk << 4) + random.nextInt(16);
		int z = ((int) (chunk >> 32) << 4) + random.nextInt(16);
		WorldHeight.Bounds bounds = user.world().heightBounds();
		int y = bounds.maximumExclusive - 1;
		while (y >= bounds.minimum && user.world().stateAt(x, y, z).material().isAir()) {
			y--;
		}
		BlockState highest = user.world().knownStateAt(x, y, z);
		if (highest == null || highest.material().isAir()) {
			return;
		}
		int destinationY = y + 1;
		Synchronizer.synchronize(user, () -> {
			if (!player.isOnline() || epoch != user.world().epoch()) {
				return;
			}
			Location from = player.getLocation().clone();
			Location randomLocation = new Location(from.getWorld(), x + 0.5D, destinationY, z + 0.5D, from.getYaw(), from.getPitch());
			PacketLogging logging = Modules.tracker().packetLogging();
			logging.logSystemMessage(user, () ->
				"TELEPORT ACTION source=Q_PRESS from=" + MathHelper.formatPosition(from.getX(), from.getY(), from.getZ()) +
					" requested=" + MathHelper.formatPosition(randomLocation.getX(), randomLocation.getY(), randomLocation.getZ()) +
					" destination_block=" + highest.material() + " destination_block_y=" + (randomLocation.getBlockY() - 1)
			);
			boolean teleported = player.teleport(randomLocation);
			logging.logSystemMessage(user, () -> {
				Location current = player.getLocation();
				return "TELEPORT ACTION RESULT source=Q_PRESS accepted=" + teleported +
					" server_position=" + MathHelper.formatPosition(current.getX(), current.getY(), current.getZ());
			});

			if (user.receives(MessageChannel.DEBUG_TELEPORT)) {
				user.sendMessage(IntavePlugin.prefix() + "Teleport to random " + player.getLocation().getBlockX() + " " + player.getLocation().getBlockY() + " " + player.getLocation().getBlockZ() + " " + " as " + ChatColor.RED + " it was command-requested");
			}
		});
	}

	static Motion lookDirection(Location location) {
		Rotation rotation = new Rotation(-location.getYaw(), location.getPitch());
		return new Motion(0, 0, 1).rotated(rotation);
	}

	private static void sendVelocityPacket(User user, Motion velocity) {
		int protocol = PacketSender.bindingOf(user).protocolVersion();
		EntityVelocityPacket packet = velocityPacket(protocol, user.entityId(), velocity);
		PacketSender.send(user, packet);
	}

	static EntityVelocityPacket velocityPacket(int protocol, int entityId, Motion velocity) {
		MutableEntityVelocityPacket packet = WirePackets.createPlayPacket(PacketType.Server.ENTITY_VELOCITY, protocol);
		packet.setEntityId(entityId);
		packet.setMotion(velocity);
		return packet;
	}

	public static void sendExplosion(Player player, Location location, float radius, Motion motion) {
		User user = UserRepository.userOf(player);
		int protocol = PacketSender.bindingOf(user).protocolVersion();
		if (protocol < 769) {
			return;
		}
		MutableExplosionPacket packet = WirePackets.createPlayPacket(PacketType.Server.EXPLOSION, protocol);
		packet.setPosition(location.getX(), location.getY(), location.getZ());
		packet.setPower(radius);
		if (protocol < 778) {
			packet.setMotion(motion);
		}
		packet.setDefaultEffects(protocol);
		PacketSender.send(user, packet);
		if (protocol >= 778 && motion != null) {
			PacketSender.send(user, new AddEntityMotionWirePacket(user.entityId(), motion));
		}
	}
}
