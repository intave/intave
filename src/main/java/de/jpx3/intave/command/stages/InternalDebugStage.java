package de.jpx3.intave.command.stages;

import de.jpx3.intave.command.CommandStage;
import de.jpx3.intave.command.SubCommand;
import de.jpx3.intave.user.User;

public final class InternalDebugStage extends CommandStage {
  private static InternalDebugStage singletonInstance;

  private InternalDebugStage() {
    super(RootStage.singletonInstance(), "debug");
  }

  @SubCommand(
    selectors = "jump",
    description = "Cause a physics false flag, resulting in a jump",
    permission = "sibyl"
  )
  public void falseFlag(User user) {
    user.meta().movement().baseMotionY = 2;
  }

  public static InternalDebugStage singletonInstance() {
    if (singletonInstance == null) {
      singletonInstance = new InternalDebugStage();
    }
    return singletonInstance;
  }
}
