# Chunk packet client fixtures

`chunk-clients.zip` contains one PLAY frame per reference client and supported
chunk packet type. Each entry is named `<client version>/<packet type>.bin`.
It starts with the client's VarInt packet ID followed by the uncompressed
payload. There is no transport length prefix. Only `CHUNK_BATCH_RECEIVED` is
serverbound.

These are synthetic inputs decoded and written back by Minecraft's packet
codecs. The packet IDs come from the client's PLAY registration order.
`ChunkPacketClientParityTest` lists which Intave protocols share each reference
client's IDs and layouts. The tests run offline with no client jars.

## Fixture contents

- The main chunk is at X = −17 and Z = 261. It contains two sections, using
  mask bits 0 and 15 on masked versions. The first section cycles through
  state IDs 1 through 17 in storage order. The 1.9 reference uses 16 entries
  because its five-bit palette writer adds an extra entry. The second section
  uses state ID 1 throughout. Before flattening, multiply each ID by 16.
- The section counts are 4,096 and 4,096 until 1.18, then 4,096 and 4,097.
  Where present, the two fluid counts are −1 and 0. These intentionally
  exercise counters that cannot be inferred from palette contents.
- Section biome IDs cycle through 2, 3 and 4 in the first section and stay at
  4 in the second. The same palettes are used for biome updates. Older column
  biomes are bytes 0 through 255 or integers cycling from 1 through 4.
- The heightmap and block entity NBT samples contain the integer `H = 12345`.
  Registry heightmaps use type 1 with one long, `0x1122334455667788`.
  Packed block entities use XZ = `0xd2`, Y = −27 and type 0.
- Legacy block light uses bytes `0x12` and `0x13`, sky light `0x34` and `0x35`.
  Light updates use sky mask `0x20001`, block mask 2, empty masks 4 and 8,
  and 2,048-byte arrays filled with `0x45`, `0x56` and `0x67`.
- The 1.8 bulk packet adds an empty chunk at (15, −13) with biome ID 1.
  The batch size is 321 and the acknowledgement requests 5.75 chunks per tick.

## Adding a reference client

1. Read the client's PLAY registration order in `EnumConnectionState`,
   `ProtocolType`, `ConnectionProtocol` or `GameProtocols`. Count the bundle
   delimiter where present. Use the serverbound registration for the batch
   acknowledgement.
2. Start from the closest client's payload without the ID. Adjust changed
   fields using the new client's layout. In the matching Minecraft runtime,
   bootstrap the registries and decode and re-encode each payload. Use
   `readPacketData` and `writePacketData` through 1.16, the buffer constructor
   and `write` through 1.20.4, and `STREAM_CODEC` with a registry-aware buffer
   from 1.20.5 onward. Check full consumption and byte equality.
3. Map packets carry opaque section bytes. Separately read and write both
   palettes with the client's block state container for 1.9–1.13, or both
   sections with `ChunkSection` or `LevelChunkSection` from 1.14 onward.
   Supply the block state registry and a biome ID map containing IDs 0–15
   where needed. Check both section boundaries and the resulting bytes.
4. Save the client-written bytes prefixed with the client packet ID. Add the
   entries to the ZIP and update the version list in the test. To run it,
   use `./gradlew test --tests de.jpx3.intave.packet.wire.chunk.ChunkPacketClientParityTest`.
