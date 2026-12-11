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

import de.jpx3.intave.annotate.Nullable;
import de.jpx3.intave.module.feedback.FeedbackQueue;
import de.jpx3.intave.packet.contract.Packet;
import de.jpx3.intave.packet.contract.immutable.CookieKey;
import de.jpx3.intave.packet.contract.immutable.CookieRequestPacket;
import de.jpx3.intave.packet.contract.immutable.CookieResponsePacket;
import de.jpx3.intave.packet.wire.cookie.CookieRequestWirePacket;
import de.jpx3.intave.share.MinecraftKey;
import de.jpx3.intave.user.User;

import java.security.SecureRandom;
import java.util.concurrent.ThreadLocalRandom;

import static de.jpx3.intave.user.meta.ProtocolMetadata.VER_1_20_5;

public final class CookieKeyGenerator implements KeyGenerator {
	private static final String NAMESPACE_CHARS = "0123456789abcdefghijklmnopqrstuvwxyz_-";
	private static final String DIGITS = "0123456789abcdefghijklmnopqrstuvwxyz-._/";
	private static final int RADIX = DIGITS.length();
	private static final long MAX_PREFIX = Long.divideUnsigned(-1L, RADIX);
	private static final long MAX_LAST_DIGIT = Long.remainderUnsigned(-1L, RADIX);
	private final String namespace;
	private final char[] digits;
	private final int maxDigits;
	private final long maxKey;

	public CookieKeyGenerator() {
		this(randomDefaultDigits());
	}

	public CookieKeyGenerator(int maxDigits) {
		this(maxDigits, randomNamespace(), shuffledDigits());
	}

	private CookieKeyGenerator(int maxDigits, String namespace, char[] digits) {
		if (maxDigits < 1 || maxDigits > 13) {
			throw new IllegalArgumentException("Cookie keys require 1 to 13 digits");
		}
		this.namespace = namespace;
		this.digits = digits;
		this.maxDigits = maxDigits;
		// 40^12 fits in an unsigned long. Thirteen digits cover every bit pattern.
		long limit = 1;
		for (int i = 0; i < maxDigits && i < 12; i++) {
			limit *= RADIX;
		}
		this.maxKey = maxDigits == 13 ? -1L : limit - 1;
	}

	private static int randomDefaultDigits() {
		return 2 + new SecureRandom().nextInt(3);
	}

	private static String randomNamespace() {
		SecureRandom random = new SecureRandom();
		int length = 2 + random.nextInt(4);
		char[] chars = new char[length];
		String candidate;
		do {
			for (int i = 0; i < length; i++) {
				chars[i] = NAMESPACE_CHARS.charAt(random.nextInt(NAMESPACE_CHARS.length()));
			}
			candidate = new String(chars);
		} while ("minecraft".equals(candidate));
		return candidate;
	}

	private static char[] shuffledDigits() {
		SecureRandom random = new SecureRandom();
		char[] shuffled = DIGITS.toCharArray();
		for (int i = shuffled.length - 1; i > 0; i--) {
			int j = random.nextInt(i + 1);
			char tmp = shuffled[i];
			shuffled[i] = shuffled[j];
			shuffled[j] = tmp;
		}
		return shuffled;
	}

	public String namespace() {
		return namespace;
	}

	@Override
	public long next(User user, long lastKey) {
		ThreadLocalRandom random = ThreadLocalRandom.current();
		long start;
		if (maxKey >= 0) {
			start = random.nextLong(maxKey + 1);
		} else {
			do {
				start = random.nextLong();
			} while (Long.compareUnsigned(start, maxKey) > 0);
		}
		FeedbackQueue queue = user.meta().connection().feedbackQueue();
		long key = start;
		do {
			if (key != lastKey && !queue.hasUserKey(key)) {
				return key;
			}
			key = key == maxKey ? 0 : key + 1;
		} while (key != start);
		if (Long.compareUnsigned(lastKey, maxKey) <= 0 && !queue.hasUserKey(lastKey)) {
			return lastKey;
		}
		return start == lastKey ? (start == maxKey ? 0 : start + 1) : start;
	}

	@Override
	public CookieRequestPacket packetFor(User user, long key) {
		if (Long.compareUnsigned(key, maxKey) > 0) {
			throw new IllegalArgumentException("Cookie key exceeds " + maxDigits + " digits");
		}
		char[] path = new char[maxDigits];
		int start = path.length;
		do {
			long quotient = Long.divideUnsigned(key, RADIX);
			path[--start] = digits[(int) (key - quotient * RADIX)];
			key = quotient;
		} while (key != 0);
		return new CookieRequestWirePacket(new MinecraftKey(namespace, new String(path, start, path.length - start)));
	}

	@Override
	public @Nullable Long keyFromPacket(Packet packet) {
		if (!(packet instanceof CookieResponsePacket) && !(packet instanceof CookieRequestPacket)) {
			return null;
		}
		MinecraftKey key = ((CookieKey) packet).key();
		String path = key.path();
		if (!namespace.equals(key.namespace()) || path.isEmpty() || path.length() > maxDigits
			|| (path.length() > 1 && path.charAt(0) == digits[0])) {
			return null;
		}
		long value = 0;
		for (int i = 0; i < path.length(); i++) {
			int digit = digitIndex(path.charAt(i));
			if (digit < 0 || Long.compareUnsigned(value, MAX_PREFIX) > 0 || (value == MAX_PREFIX && digit > MAX_LAST_DIGIT)) {
				return null;
			}
			value = value * RADIX + digit;
		}
		return value;
	}

	private int digitIndex(char c) {
		for (int i = 0; i < digits.length; i++) {
			if (digits[i] == c) {
				return i;
			}
		}
		return -1;
	}

	@Override
	public boolean supportedOn(int protocolVersion) {
		return protocolVersion >= VER_1_20_5;
	}

	@Override
	public int weight() {
		return 2;
	}
}
