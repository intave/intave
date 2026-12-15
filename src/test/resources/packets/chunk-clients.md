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

## Reader inputs

`chunk-client-inputs.zip` stores the original payloads passed to the reference
clients. Entries use `<version>/<packet type>/<case>.bin` and omit the packet ID.
This includes 1.7.10, whose two writer frames are built in the test. The tests
require complete consumption and check decoded fields again after re-encoding.
Palette header and counter cases also require byte equality. Other cases allow
normalization of VarInts, booleans, bit sets, duplicate map keys and compression.

- For each applicable packet, vary the first block or biome palette header
  over all 256 bytes. Follow it with storage matching the client's effective
  width and a second section to detect a wrong boundary. Direct palettes use
  the block registry and a biome ID map sized for the vanilla registry width
  (six bits through 1.21.3, seven from 1.21.4). A negotiated custom registry
  can have a different width.
- The test also sweeps the entire signed short range for section counts.
  When there are two counters, the fluid value is the bitwise complement
  of the block count. This covers each field independently.
- Other cases sample legacy full, partial and bulk chunks with and without
  sky light, optional tags, repeated heightmap keys, light lengths and masks,
  empty and repeated biome columns, unload coordinates and batch primitives.
  `rejectNullHeight` records a client rejection on protocols 755–769.

To extend these inputs, run the matching client's packet reader on the raw
payload and check that it consumes the buffer. For palette and counter cases,
also pass the varied section to the client's section reader (the block state
container before 1.14). Verify full consumption, write it back and record the
resulting palette width and counter values. Keep the **original** input in the
ZIP even if the client writes a different header. This tests packet and section
decoding, without applying the chunk to a running world.

For consecutive headers verified to differ only in that one byte and to have
the same effective width, save the first payload and add one tab-separated row
to `headers.tsv`. The columns are entry path, zero-based payload offset, first
header, last header (inclusive) and effective bits per entry, all numbers in
decimal. Use `block` or `biome` as the case prefix. The test expands each range
and checks that every header occurs exactly once per applicable palette.

## Writer fixture contents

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

## Adding a reference client to the writer fixtures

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
