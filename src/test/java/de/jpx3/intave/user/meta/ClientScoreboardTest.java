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

package de.jpx3.intave.user.meta;

import de.jpx3.intave.share.TeamCollisionRule;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

final class ClientScoreboardTest {
  @Test
  void duplicatePacketsDoNotRescheduleARecordedSidebar() {
    ClientScoreboard board = new ClientScoreboard();
    board.setObjective("match", "Title");
    board.setDisplayObjective("sidebar", "match");
    board.setScore("line", "match", 1, null);
    board.recordingSnapshot("Player");
    board.setObjective("match", "Title");
    board.setDisplayObjective("sidebar", "match");
    board.setScore("line", "match", 1, null);
    board.resetScore("other", null);
    assertFalse(board.sidebarDirty());
    board.setScore("line", "match", 1, "new text");
    board.setScore("line", "match", 1, "new text");
    assertTrue(board.sidebarDirty());
    assertEquals(Collections.singletonList("new text"), board.recordingSnapshot("Player").lines());
  }

  @Test
  void onlyRecordingSnapshotsConsumeSidebarChanges() {
    ClientScoreboard board = new ClientScoreboard();
    assertFalse(board.sidebarDirty());
    List<String> entries = Collections.singletonList("line");
    for (Runnable change : Arrays.<Runnable>asList(
      () -> board.setObjective("match", "Title"),
      () -> board.setDisplayObjective("sidebar", "match"),
      () -> board.setScore("line", "match", 1, null),
      () -> board.createTeam("team", "", "", "red", entries),
      () -> board.updateTeam("team", "prefix", "", "red"),
      () -> board.removeTeamEntries("team", entries),
      () -> board.addTeamEntries("team", entries),
      () -> board.removeTeam("team"),
      () -> board.resetScore("line", "match"),
      () -> board.removeObjective("match")
    )) {
      change.run();
      ClientScoreboard.Snapshot expected = board.snapshot("Player");
      assertTrue(board.sidebarDirty());
      assertEquals(expected, board.recordingSnapshot("Player"));
      assertFalse(board.sidebarDirty());
      assertEquals(expected, board.recordingSnapshot("Player"), "a new recording needs the full sidebar");
    }
  }

  @Test
  void bothTeamsCanPreventPushesAsMembershipAndRulesChange() {
    ClientScoreboard board = new ClientScoreboard();
    board.createTeam("red", "", "", "red", TeamCollisionRule.PUSH_OTHER_TEAMS, Arrays.asList("Observer", "Player"));
    assertTrue(board.permitsEntityPush("Observer", "Player"));
    assertFalse(board.permitsEntityPush("Observer", "mob"));
    board.createTeam("blue", "", "", "blue", TeamCollisionRule.NEVER, Collections.singletonList("Player"));
    board.updateTeam("red", "", "", "red", TeamCollisionRule.ALWAYS);
    assertFalse(board.permitsEntityPush("Observer", "Player"));
    board.updateTeam("blue", "", "", "blue", TeamCollisionRule.PUSH_OWN_TEAM);
    assertTrue(board.permitsEntityPush("Observer", "Player"));
    board.addTeamEntries("blue", Collections.singletonList("Observer"));
    assertFalse(board.permitsEntityPush("Observer", "Player"));
    board.removeTeam("blue");
    assertTrue(board.permitsEntityPush("Observer", "Player"));
  }

  @Test
  void reproducesScoreOrderTeamFormattingAndModernDisplayNames() {
    ClientScoreboard scoreboard = new ClientScoreboard();
    scoreboard.setObjective("match", "Match stats");
    scoreboard.setDisplayObjective("sidebar", "match");
    scoreboard.setScore("kills", "match", 8, null);
    scoreboard.setScore("deaths", "match", 2, "\u00a7cDeaths: 2");
    scoreboard.setScore("assists", "match", 5, null);
    scoreboard.createTeam(
      "kills-line", () -> "Kills: ", () -> "!", "green",
      Collections.singletonList("kills")
    );

    ClientScoreboard.Snapshot snapshot = scoreboard.snapshot("Player");

    assertEquals("Match stats", snapshot.title());
    assertEquals(
      Arrays.asList("\u00a7aKills: \u00a7akills!", "assists", "\u00a7cDeaths: 2"),
      snapshot.lines()
    );
  }

  @Test
  void resolvesTeamTextOnlyForRenderedLines() {
    ClientScoreboard scoreboard = new ClientScoreboard();
    scoreboard.setObjective("board", "Title");
    scoreboard.setDisplayObjective("sidebar", "board");
    scoreboard.setScore("shown", "board", 1, null);
    AtomicInteger shownLookups = new AtomicInteger();
    AtomicInteger hiddenLookups = new AtomicInteger();
    scoreboard.createTeam(
      "shown-line", () -> "Shown " + shownLookups.incrementAndGet(), () -> "", "reset",
      Collections.singletonList("shown")
    );
    scoreboard.createTeam(
      "nametag", () -> "Hidden " + hiddenLookups.incrementAndGet(), () -> "", "reset",
      Collections.singletonList("OtherPlayer")
    );

    assertEquals(Collections.singletonList("Shown 1shown"), scoreboard.snapshot("Player").lines());
    assertEquals(1, shownLookups.get());
    assertEquals(0, hiddenLookups.get());
  }

  @Test
  void omitsClientHiddenScoresBeforeApplyingTheFifteenLineLimit() {
    ClientScoreboard scoreboard = new ClientScoreboard();
    scoreboard.setObjective("board", "Title");
    scoreboard.setDisplayObjective("sidebar", "board");
    for (int score = 1; score <= 15; score++) {
      scoreboard.setScore("line-" + score, "board", score, null);
    }
    scoreboard.setScore("#hidden", "board", 100, null);

    ClientScoreboard.Snapshot snapshot = scoreboard.snapshot("Player");

    assertEquals(15, snapshot.lines().size());
    assertEquals("line-15", snapshot.lines().get(0));
    assertEquals("line-1", snapshot.lines().get(14));
  }

  @Test
  void selectsThePlayersColoredSidebarAndFallsBackAfterTeamRemoval() {
    ClientScoreboard scoreboard = new ClientScoreboard();
    scoreboard.setObjective("normal", "Normal");
    scoreboard.setObjective("red", "Red team");
    scoreboard.setDisplayObjective("sidebar", "normal");
    scoreboard.setDisplayObjective("team_red", "red");
    scoreboard.setScore("normal-line", "normal", 1, null);
    scoreboard.setScore("red-line", "red", 1, null);
    scoreboard.createTeam("players", () -> "", () -> "", "red", Collections.singletonList("Player"));

    assertEquals("Red team", scoreboard.snapshot("Player").title());
    assertEquals(Collections.singletonList("red-line"), scoreboard.snapshot("Player").lines());

    scoreboard.removeTeam("players");

    assertEquals("Normal", scoreboard.snapshot("Player").title());
    assertEquals(Collections.singletonList("normal-line"), scoreboard.snapshot("Player").lines());
  }

  @Test
  void appliesScoreAndObjectiveRemovalsAndLimitsTheSidebarToFifteenLines() {
    ClientScoreboard scoreboard = new ClientScoreboard();
    scoreboard.setObjective("board", "Title");
    scoreboard.setDisplayObjective("sidebar", "board");
    for (int score = 1; score <= 20; score++) {
      scoreboard.setScore("line-" + score, "board", score, null);
    }

    assertEquals(15, scoreboard.snapshot("Player").lines().size());
    assertEquals("line-20", scoreboard.snapshot("Player").lines().get(0));

    scoreboard.resetScore("line-20", "board");
    assertEquals("line-19", scoreboard.snapshot("Player").lines().get(0));
    scoreboard.resetScore("line-19", null);
    assertEquals("line-18", scoreboard.snapshot("Player").lines().get(0));

    scoreboard.removeObjective("board");
    assertNull(scoreboard.snapshot("Player").title());
    assertEquals(Collections.emptyList(), scoreboard.snapshot("Player").lines());
  }
}
