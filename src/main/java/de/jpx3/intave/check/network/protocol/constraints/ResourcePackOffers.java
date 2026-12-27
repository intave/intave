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

package de.jpx3.intave.check.network.protocol.constraints;

import java.util.HashMap;
import java.util.Map;

import static de.jpx3.intave.packet.contract.immutable.ResourcePackStatusPacket.*;

public final class ResourcePackOffers {
  // Protocol 47 echoes the hash, which can be empty or shared by concurrent offers.
  private final Map<String, Pending> byHash = new HashMap<>();

  public void reset() {
    byHash.clear();
  }

  public void sent(String hash) {
    byHash.computeIfAbsent(hash, ignored -> new Pending()).offered++;
  }

  public boolean receive(String hash, int action) {
    Pending pending = byHash.get(hash);
    if (pending == null || !pending.receive(action)) {
      return false;
    }
    if (pending.offered == 0 && pending.accepted == 0) {
      byHash.remove(hash);
    }
    return true;
  }

  private static final class Pending {
    private int offered;
    private int accepted;

    private boolean receive(int action) {
      switch (action) {
        case ACCEPTED:
        case DECLINED:
          if (offered == 0) {
            return false;
          }
          offered--;
          if (action == ACCEPTED) {
            accepted++;
          }
          return true;
        case SUCCESSFULLY_LOADED:
        case FAILED_DOWNLOAD:
          if (accepted > 0) {
            accepted--;
          } else {
            // A client may send a final result without a separate acceptance.
            offered--;
          }
          return true;
        default:
          return false;
      }
    }
  }
}
