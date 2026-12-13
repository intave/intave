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

import java.util.Arrays;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;
import java.util.stream.Collectors;

import static de.jpx3.intave.IntaveControl.ENFORCE_CLASSIC_KEY_GENERATORS;

public final class KeyGenerators {
	public final static KeyGenerator COOKIE = new CookieKeyGenerator();
	public final static KeyGenerator PING = new PingKeyGenerator();
	public final static KeyGenerator TRANSACTION = new TransactionKeyGenerator();
	public final static KeyGenerator RESOURCE_PACK = new ResourcePackKeyGenerator();
	public final static KeyGenerator KEEP_ALIVE = new KeepAliveKeyGenerator();
	public final static KeyGenerator CHUNK_BATCH_FINISHED = new ChunkBatchEndGenerator();

	public final static List<KeyGenerator> AS_LIST = Arrays.asList(
		COOKIE,
		PING,
		TRANSACTION,
		RESOURCE_PACK
	);

	private static final List<KeyGenerator> CLASSIC_ONLY = Arrays.asList(
		PING,
		TRANSACTION
	);
	private static final long MILLIS_PER_DAY = 86_400_000L;

	private KeyGenerators() {
	}

	public static boolean isClassicOnlyForDay(long epochDay) {
		long mixed = epochDay * 0x9e3779b97f4a7c15L;
		mixed = (mixed ^ (mixed >>> 30)) * 0xbf58476d1ce4e5b9L;
		mixed = (mixed ^ (mixed >>> 27)) * 0x94d049bb133111ebL;
		mixed ^= (mixed >>> 31);
		return Long.remainderUnsigned(mixed, 100L) < 70L;
	}

	public static List<KeyGenerator> activeGenerators(int protocolVersion, boolean inBundle) {
		return activeGenerators(protocolVersion, inBundle, isClassicOnlyForDay(System.currentTimeMillis() / MILLIS_PER_DAY) || ENFORCE_CLASSIC_KEY_GENERATORS);
	}

	public static List<KeyGenerator> activeGenerators(int protocolVersion, boolean inBundle, boolean classicOnly) {
		List<KeyGenerator> source = classicOnly ? CLASSIC_ONLY : AS_LIST;
		return source.stream()
			.filter(generator -> generator.supportedOn(protocolVersion) && (inBundle || !generator.requiresInBundle()))
			.collect(Collectors.toList());
	}

	public static List<KeyGenerator> matchingGenerators(int protocolVersion) {
		return matchingGenerators(protocolVersion, false);
	}

	public static List<KeyGenerator> matchingGenerators(int protocolVersion, boolean inBundle) {
		return activeGenerators(protocolVersion, inBundle, false);
	}
}
