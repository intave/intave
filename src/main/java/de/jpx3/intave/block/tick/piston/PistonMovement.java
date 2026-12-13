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

package de.jpx3.intave.block.tick.piston;

import de.jpx3.intave.block.shape.BlockShape;
import de.jpx3.intave.block.shape.BlockShapes;
import de.jpx3.intave.share.BlockPosition;
import de.jpx3.intave.share.BoundingBox;
import de.jpx3.intave.share.Direction;
import de.jpx3.intave.share.Position;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

/** One client block event, at the beginning of one of its two half-block steps. */
public final class PistonMovement {
  private final BlockPosition base;
  private final Direction facing;
  private final boolean extending;
  private final List<MovedBlock> blocks;
  private final double progress;
  private final BoundingBox baseShape;
  private final BlockShape headShape;
  private final BlockShape baseCollision;
  private final List<BlockShape> movedShapes;

  public PistonMovement(BlockPosition base, Direction facing, boolean extending, List<MovedBlock> blocks) {
    this(base, facing, extending, Collections.unmodifiableList(new ArrayList<>(blocks)), 0.0);
  }

  private PistonMovement(BlockPosition base, Direction facing, boolean extending, List<MovedBlock> blocks, double progress) {
    this.base = base;
    this.facing = facing;
    this.extending = extending;
    this.blocks = blocks;
    this.progress = progress;
    this.baseShape = axialBox(0, 0.75, 0, 0);
    // The collision shape uses the short arm while extending. The push uses the
    // moved head state, which has its own SHORT predicate during retraction.
    headShape = BlockShapes.fromElementaryBoxes(head(extending != (progress == 1.0)));
    baseCollision = extending ? baseShape : BlockShapes.merge(baseShape, headShape);
    movedShapes = new ArrayList<>(blocks.size());
    for (MovedBlock block : blocks) {
      movedShapes.add(BlockShapes.fromElementaryBoxes(block.at(direction(), progress)));
    }
  }

  public BlockPosition base() {
    return base;
  }

  public Direction facing() {
    return facing;
  }

  public boolean extending() {
    return extending;
  }

  public List<MovedBlock> blocks() {
    return blocks;
  }

  public Direction direction() {
    return extending ? facing : facing.getOpposite();
  }

  public boolean near(Position position, double distance) {
    for (MovedBlock block : blocks) {
      double dx = block.source.getX() + 0.5 - position.getX();
      double dy = block.source.getY() + 0.5 - position.getY();
      double dz = block.source.getZ() + 0.5 - position.getZ();
      if (dx * dx + dy * dy + dz * dz <= distance * distance) return true;
    }
    return false;
  }

  private List<BoundingBox> head(boolean shortArm) {
    double offset = extending ? progress : 1 - progress;
    List<BoundingBox> head = new ArrayList<>(2);
    head.add(axialBox(0.75, 1, 0, offset));
    head.add(axialBox(shortArm ? 0 : -0.25, 0.75, 0.375, offset));
    return head;
  }

  // Coordinates run from the back to the front of the piston along its facing.
  private BoundingBox axialBox(double from, double to, double inset, double offset) {
    double min = facing.axisDirection().offset() > 0 ? from + offset : 1 - to - offset;
    double max = facing.axisDirection().offset() > 0 ? to + offset : 1 - from - offset;
    boolean x = facing.normalX() != 0, y = facing.normalY() != 0, z = facing.normalZ() != 0;
    return new BoundingBox(
      x ? min : inset, y ? min : inset, z ? min : inset,
      x ? max : 1 - inset, y ? max : 1 - inset, z ? max : 1 - inset
    ).offset(base.getX(), base.getY(), base.getZ());
  }

  // The client stores a moving block entity at its destination even at progress zero.
  @Nullable BlockShape collisionAt(int x, int y, int z) {
    if (matches(base, x, y, z)) return baseCollision;
    boolean head = matches(base, x - facing.normalX(), y - facing.normalY(), z - facing.normalZ());
    if (head && extending) return headShape;
    Direction motion = direction();
    boolean cleared = head;
    for (int i = 0; i < blocks.size(); i++) {
      BlockPosition source = blocks.get(i).source;
      if (matches(source, x - motion.normalX(), y - motion.normalY(), z - motion.normalZ())) {
        return movedShapes.get(i);
      }
      if (matches(source, x, y, z)) cleared = true;
    }
    return cleared ? BlockShapes.emptyShape() : null;
  }

  private static boolean matches(BlockPosition pos, int x, int y, int z) {
    return pos.getX() == x && pos.getY() == y && pos.getZ() == z;
  }

  void collectShapes(BoundingBox query, Direction noClip, List<BlockShape> shapes) {
    if (baseShape.intersectsWith(query)) shapes.add(baseShape);
    if (progress < 1.0 && direction() == noClip) return;
    if (headShape.intersectsWith(query)) shapes.add(headShape);
    for (BlockShape shape : movedShapes) {
      if (shape.intersectsWith(query)) shapes.add(shape);
    }
  }

  void push(PistonPush push) {
    // Retracting bases are installed before pulled blocks. Extending heads
    // are installed after the moved blocks, in reverse push order.
    if (!extending) push.head(direction(), head(progress > 0.25), base);
    for (int i = blocks.size() - 1; i >= 0; i--) {
      push.block(direction(), movedShapes.get(i).elementaryBoxes(), blocks.get(i));
    }
    if (extending) push.head(direction(), head(false), null);
  }

  boolean lastStep() {
    return progress == 0.5;
  }

  PistonMovement advance() {
    return new PistonMovement(base, facing, extending, blocks, progress + 0.5);
  }

  /** Local collision boxes captured before the source block is replaced. */
  public static final class MovedBlock {
    private final BlockPosition source;
    private final List<BoundingBox> boxes;
    private final boolean slime;
    private final boolean honey;

    public MovedBlock(BlockPosition source, List<BoundingBox> boxes, boolean slime, boolean honey) {
      this.source = source;
      this.boxes = Collections.unmodifiableList(new ArrayList<>(boxes));
      this.slime = slime;
      this.honey = honey;
    }

    public BlockPosition source() {
      return source;
    }

    public List<BoundingBox> boxes() {
      return boxes;
    }

    public boolean slime() {
      return slime;
    }

    public boolean honey() {
      return honey;
    }

    private List<BoundingBox> at(Direction direction, double progress) {
      List<BoundingBox> result = new ArrayList<>(boxes.size());
      for (BoundingBox box : boxes) {
        result.add(box.offset(
          source.getX() + direction.normalX() * progress,
          source.getY() + direction.normalY() * progress,
          source.getZ() + direction.normalZ() * progress
        ));
      }
      return result;
    }

    @Override
    public boolean equals(Object obj) {
      if (!(obj instanceof MovedBlock)) return false;
      MovedBlock other = (MovedBlock) obj;
      return source.equals(other.source) && boxes.equals(other.boxes) && slime == other.slime && honey == other.honey;
    }

    @Override
    public int hashCode() {
      return Objects.hash(source, boxes, slime, honey);
    }
  }
}
