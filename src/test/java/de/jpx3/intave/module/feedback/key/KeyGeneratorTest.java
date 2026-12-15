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

package de.jpx3.intave.module.feedback.key;

import de.jpx3.intave.module.feedback.IdGeneratorMode;
import de.jpx3.intave.module.feedback.NativeFeedbackTestSupport;
import de.jpx3.intave.packet.wire.connection.PongWirePacket;
import de.jpx3.intave.packet.wire.cookie.CookieResponseWirePacket;
import de.jpx3.intave.packet.wire.cookie.StoreCookieWirePacket;
import de.jpx3.intave.packet.wire.window.TransactionAckWirePacket;
import de.jpx3.intave.packet.wire.window.TransactionWirePacket;
import de.jpx3.intave.share.MinecraftKey;
import de.jpx3.intave.user.UserFactory;
import io.netty.buffer.Unpooled;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

final class KeyGeneratorTest {
	private final TransactionKeyGenerator transaction = new TransactionKeyGenerator();
	private final PingKeyGenerator ping = new PingKeyGenerator();
	private final CookieKeyGenerator cookie = new CookieKeyGenerator(13);

	@Test
	void generatedKeysFitEveryConfiguredWidth() throws Exception {
		try (var ignored = new NativeFeedbackTestSupport()) {
			var user = UserFactory.createFallback();
			for (int width = 1; width <= 13; width++) {
				var generator = new CookieKeyGenerator(width);
				long last = Long.MIN_VALUE;
				for (int i = 0; i < 100; i++) {
					long key = generator.next(user, last);
					assertNotEquals(last, key);
					var request = generator.packetFor(user, key);
					assertTrue(request.key().path().length() <= width);
					assertEquals(key, generator.keyFromPacket(request));
					last = key;
				}
			}
			var single = new CookieKeyGenerator(1);
			assertThrows(IllegalArgumentException.class, () -> single.packetFor(user, 40));
			assertNull(single.keyFromPacket(cookie.packetFor(user, 40)));
		}
	}

	@Test
	void supportedProtocolsMatchTheWirePackets() {
		assertTrue(transaction.supportedOn(5));
		assertFalse(transaction.supportedOn(46));
		assertTrue(transaction.supportedOn(47));
		assertTrue(transaction.supportedOn(754));
		assertFalse(transaction.supportedOn(755));
		assertFalse(ping.supportedOn(754));
		assertTrue(ping.supportedOn(755));
		assertTrue(ping.supportedOn(766));
		assertFalse(cookie.supportedOn(765));
		assertTrue(cookie.supportedOn(766));
	}

	@Test
	void signedKeysSurviveBothDirectionsAndRejectUnrelatedPackets() throws Exception {
		try (var ignored = new NativeFeedbackTestSupport()) {
			var user = UserFactory.createFallback();
			for (short key : new short[]{Short.MIN_VALUE, -1, 0, 1, Short.MAX_VALUE}) {
				var request = transaction.packetFor(user, key);
				assertTrue(request.isResponsePrompting());
				assertEquals(key, transaction.keyFromPacket(request));
				assertEquals(key, transaction.keyFromPacket(new TransactionAckWirePacket(0, key, true)));
				assertNull(transaction.keyFromPacket(new TransactionAckWirePacket(0, key, false)));
				assertNull(transaction.keyFromPacket(new TransactionWirePacket(0, key, true)));

				var sent = ping.packetFor(user, key);
				assertEquals(key, sent.id());
				assertEquals(key, ping.keyFromPacket(sent));
				assertEquals(key, ping.keyFromPacket(new PongWirePacket(sent.id())));
				assertNull(ping.keyFromPacket(new PongWirePacket(sent.id() ^ 0x10000)));
				assertNull(ping.keyFromPacket(request));
				assertNull(transaction.keyFromPacket(sent));
			}
		}
	}

	@Test
	void cookieKeysPreserveAllBitsAndIgnoreThePayload() throws Exception {
		try (var ignored = new NativeFeedbackTestSupport()) {
			var user = UserFactory.createFallback();
			for (long value : new long[]{Long.MIN_VALUE, -1L, 0L, 1L, 39L, 40L, 0x100000001L, Long.MAX_VALUE}) {
				var request = cookie.packetFor(user, value);
				assertEquals(value, cookie.keyFromPacket(request));
				assertEquals(value, cookie.keyFromPacket(new CookieResponseWirePacket(request.key(), null)));
				assertEquals(value, cookie.keyFromPacket(new CookieResponseWirePacket(request.key(), new byte[]{1})));
				assertNull(cookie.keyFromPacket(new StoreCookieWirePacket(request.key(), new byte[]{1})));
			}
		}
	}

	@Test
	void cookieNamesUseTheFewestBase40DigitsOnTheWire() throws Exception {
		try (var ignored = new NativeFeedbackTestSupport()) {
			var user = UserFactory.createFallback();
			var buffer = Unpooled.buffer();
			try {
				for (int digits = 1; digits <= 13; digits++) {
					var boundary = java.math.BigInteger.valueOf(40).pow(digits - 1);
					for (long value : new long[]{boundary.longValue(), boundary.longValue() - 1}) {
						var request = cookie.packetFor(user, value);
						MinecraftKey.STREAM_CODEC.encode(buffer.clear(), request.key());
						int expected = value == boundary.longValue() || value == 0 ? digits : digits - 1;
						assertEquals(cookie.namespace().length() + 2 + expected, buffer.readableBytes()); // Length byte, namespace, and ":".
						var decoded = MinecraftKey.STREAM_CODEC.decode(buffer);
						assertEquals(value, cookie.keyFromPacket(new CookieResponseWirePacket(decoded, null)));
					}
				}
			} finally {
				buffer.release();
			}
		}
	}

	@Test
	void cookieKeysMustHaveTheExactGeneratedForm() throws Exception {
		String ns = cookie.namespace();
		String zero = cookie.packetFor(UserFactory.createFallback(), 0L).key().path();
		String one = cookie.packetFor(UserFactory.createFallback(), 1L).key().path();
		String maxDigit = cookie.packetFor(UserFactory.createFallback(), 39L).key().path();
		String overflow = maxDigit.repeat(13);
		String tooLong = one + zero.repeat(13);
		for (String key : new String[]{"other:1", ns + ":", ns + ":" + zero + one, ns + ":A", ns + ":!", ns + ":" + overflow, ns + ":" + tooLong}) {
			assertNull(cookie.keyFromPacket(new CookieResponseWirePacket(MinecraftKey.parse(key), null)), key);
		}
		var other = new CookieKeyGenerator();
		assertNotEquals(ns, other.namespace());
	}

	@Test
	void classicOnlyModeRestrictsActiveGeneratorsToPingAndTransaction() {
		assertEquals(List.of(KeyGenerators.TRANSACTION), KeyGenerators.activeGenerators(47, false, true));
		assertEquals(List.of(KeyGenerators.PING), KeyGenerators.activeGenerators(755, false, true));
		assertEquals(List.of(KeyGenerators.PING), KeyGenerators.activeGenerators(777, false, true));
		List<KeyGenerator> full = KeyGenerators.activeGenerators(777, false, false);
		assertTrue(full.contains(KeyGenerators.COOKIE));
		assertTrue(full.contains(KeyGenerators.PING));
		assertTrue(full.contains(KeyGenerators.RESOURCE_PACK));
		assertEquals(KeyGenerators.isClassicOnlyForDay(20000L), KeyGenerators.isClassicOnlyForDay(20000L));
		int classicDays = 0;
		for (long day = 20000L; day < 21000L; day++) {
			if (KeyGenerators.isClassicOnlyForDay(day)) {
				classicDays++;
			}
		}
		assertTrue(classicDays >= 650 && classicDays <= 750, "Expected ~700 classic days, got " + classicDays);
	}

	@Test
	void spoofModesMatchTargetAntiCheatPatterns() throws Exception {
		try (var ignored = new NativeFeedbackTestSupport()) {
			var user = UserFactory.createFallback();
			for (IdGeneratorMode mode : new IdGeneratorMode[]{
				IdGeneratorMode.SPOOF_GRIM, IdGeneratorMode.SPOOF_VULCAN, IdGeneratorMode.SPOOF_MATRIX,
				IdGeneratorMode.SPOOF_KARHU, IdGeneratorMode.SPOOF_VERUS, IdGeneratorMode.SPOOF_POLAR
			}) {
				List<Integer> ids = new ArrayList<>();
				long last = Long.MIN_VALUE;
				for (int i = 0; i < 6; i++) {
					last = mode.generate(user, last);
					assertTrue(last >= Short.MIN_VALUE && last <= Short.MAX_VALUE, mode.name());
					ids.add((int) last);
				}
				assertFalse(matchesIntave(ids), mode + " matched INTAVE: " + ids);
				assertTrue(matchesTarget(mode, ids), mode + " did not match target: " + ids);
			}
			assertEquals(IdGeneratorMode.modeForDay(20000L), IdGeneratorMode.modeForDay(20000L));
			Set<IdGeneratorMode> seenModes = new HashSet<>();
			for (long day = 20000L; day < 20100L; day++) {
				seenModes.add(IdGeneratorMode.modeForDay(day));
			}
			assertEquals(6, seenModes.size(), "Expected all 6 spoof modes across 100 days, got " + seenModes);
		}
	}

	private static boolean matchesIntave(List<Integer> ids) {
		List<Integer> diffs = differences(ids);
		boolean randomBelowShort = ids.stream().allMatch(id -> id < Short.MIN_VALUE) && new HashSet<>(diffs).size() > 1;
		boolean steadyVulcanLegacy = ids.get(0) >= -23767 && ids.get(0) <= -23762 && countsBy(diffs, 1);
		boolean steadyNegativeLegacy = ids.get(0) <= -3001 && countsBy(diffs, -1);
		boolean containsZeroFromLow = ids.get(0) < -3000 && ids.contains(0);
		return randomBelowShort || steadyVulcanLegacy || steadyNegativeLegacy || containsZeroFromLow;
	}

	private static boolean matchesTarget(IdGeneratorMode mode, List<Integer> ids) {
		List<Integer> diffs = differences(ids);
		switch (mode) {
			case SPOOF_GRIM:
				return ids.get(0) == 0 && countsBy(diffs, -1);
			case SPOOF_VULCAN:
				return ids.get(1) - ids.get(0) != 1 && ids.get(1) >= Short.MIN_VALUE && ids.get(1) <= -32700
					&& countsBy(diffs.subList(1, diffs.size()), 1);
			case SPOOF_MATRIX:
				return ids.get(0) >= 95 && ids.get(0) <= 105 && countsBy(diffs, 1);
			case SPOOF_KARHU:
				return ids.get(0) == Short.MIN_VALUE + 1 && ids.get(1) >= -3000 && ids.get(1) <= -2995
					&& countsBy(diffs.subList(1, diffs.size()), -1);
			case SPOOF_VERUS:
				return countsBy(diffs, 1) && (ids.get(0) < 95 || ids.get(0) > 105);
			case SPOOF_POLAR:
				return diffs.get(0) >= 100 && countsBy(diffs.subList(1, diffs.size()), -1);
			default:
				return false;
		}
	}

	private static List<Integer> differences(List<Integer> ids) {
		List<Integer> diffs = new ArrayList<>(ids.size() - 1);
		for (int i = 1; i < ids.size(); i++) {
			diffs.add(ids.get(i) - ids.get(i - 1));
		}
		return diffs;
	}

	private static boolean countsBy(List<Integer> diffs, int step) {
		for (int diff : diffs) {
			if (diff != step) return false;
		}
		return true;
	}
}
