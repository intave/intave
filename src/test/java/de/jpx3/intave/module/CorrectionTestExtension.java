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

package de.jpx3.intave.module;

import de.jpx3.intave.module.correction.CorrectionProcessor;
import org.junit.jupiter.api.extension.AfterEachCallback;
import org.junit.jupiter.api.extension.BeforeEachCallback;
import org.junit.jupiter.api.extension.ExtensionContext;

public final class CorrectionTestExtension implements BeforeEachCallback, AfterEachCallback {
  private final CorrectionProcessor processor = new CorrectionProcessor(message -> {});
  private ModulePool pool;
  private CorrectionProcessor previous;

  @Override
  public void beforeEach(ExtensionContext context) throws ReflectiveOperationException {
    var field = Modules.class.getDeclaredField("pool");
    field.setAccessible(true);
    pool = (ModulePool) field.get(null);
    previous = pool.lookup(CorrectionProcessor.class);
    pool.loadModule(processor);
  }

  @Override
  public void afterEach(ExtensionContext context) {
    pool.unloadModule(processor);
    if (previous != null) {
      pool.loadModule(previous);
    }
  }
}
