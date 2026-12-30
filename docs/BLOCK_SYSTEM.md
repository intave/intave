# Intave block system

## Reading a player's world

`user.world()` contains the columns, block changes and predictions visible to that player.
`user.blocks()` reads those states and resolves shapes for the player's protocol.
A chunk can still be awaiting acknowledgement even when it exists on the server.

Use `knownStateAt` when the distinction between missing terrain and known air matters.
`stateAt` falls back to the default air state for missing terrain.

```java
BlockView blocks = user.blocks();
BlockState state = blocks.knownStateAt(position);
if (state == null) {
  return;
}
Material type = state.material();
BlockShape outline = blocks.outlineShapeAt(state, position);
BlockShape collision = blocks.playerCollisionShapeAt(state, position);
```

Here `position` is an Intave `BlockPosition` and `Material` is
`de.jpx3.intave.block.type.Material`. Passing the same state to both queries avoids
reading the cell again between lookups.

## Block definitions and states

`Blocks.forProtocol(protocol)` selects the registry for a wire ID. Registries can
share a block definition when its properties and their possible values agree.
A `BlockState` is immutable. Changing a property selects another canonical state.

```java
BlockRegistry registry = Blocks.forProtocol(user.protocolVersion());
BlockState state = registry.stateById(wireId);
BlockProperties physics = state.block().properties(user.protocolVersion());
BlockState top = registry.get(Material.OAK_SLAB).defaultBlockState()
  .withProperty(BlockStateProperties.SLAB_TYPE, SlabType.TOP);
```

Use `registry.stateId(state)` to encode a state in that registry.
`state.indexInBlock()` identifies a state within its definition.
`state.globalId()` is local to the running process.

## Shapes and caching

Block implementations provide local geometry. Use `shape.toWorldSpace(position)`
to place a local shape at a block. The player's block view already returns shapes
in world coordinates. Use `shape.toLocalSpace(position)` to store local boxes.
Both methods also accept separate `x, y, z` coordinates.

- `outlineShapeAt` returns the selection outline for targeting.
- `interactionShapeAt` provides the additional shape used for interaction ray tracing.
- `collisionShapeAt(x, y, z)` returns collision geometry without a moving entity.
- `playerCollisionShapeAt(state, position)` uses the player's current movement.
- `collisionShapeAt(environment, state, x, y, z)` uses a simulation candidate.

Each `PacketBlockView` owns a bounded cache. Lookups check the state, coordinates,
protocol and world lifetime. Callers do not need to invalidate shapes.
A block overrides `shapeCacheBehavior(protocol)` when the default is insufficient.

| Behavior | When to use it | Example |
| --- | --- | --- |
| `STATE` | All shapes depend only on state, position and protocol. | Stairs with a shape property |
| `NEIGHBORS` | Nearby terrain affects the shape. A world revision invalidates the entry. | Legacy fences |
| `DYNAMIC` | Movement, equipment or animation can change geometry without a block update. Each lookup recomputes it. | Scaffolding and moving pistons |

## Recording and replay

State JSON contains the block definition's material, a protocol that defines the
state and its named properties. This preserves states such as a filled 1.13
cauldron, whose water level belongs to the cauldron definition. Shapes belong
to the view and are resolved separately.

Movement frames reference a `BlockStateKey` in the recording's state table.
The reader resolves saved properties through the recording's client registry,
including older recordings whose indices came from another server.
Replay can reuse recorded collision boxes for static states. It recomputes
neighbor-dependent and dynamic collisions using the replay world and movement.
