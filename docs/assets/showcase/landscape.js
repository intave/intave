// Each character in the elevation maps is one block. The direction of travel
// is left to right, and the empty two-column gap is the jump.
const islands = [
  '              000 ',
  '  110    00000000 ',
  '  1000  000000000 ',
  ' 10000  000000000 ',
  '000000  000000000 ',
  '000000  000000000 ',
  ' 000--   0-000000 ',
  '   -       -- --  '
];

let world;
function createWorld() {
  const cells = [];
  for (const [row, cellsInRow] of islands.entries()) {
    for (const [column, tile] of [...cellsInRow].entries()) {
      if (tile === ' ') {
        continue;
      }
      const x = column - 4, z = row - 4, y = tile === '-' ? -1 : Number(tile);
      const random = randomSequence(3579 + column * 293 + row * 23);
      const left = x < 2;
      const r = Math.hypot(x + 1, z);
      const start = left ? .075 + r * .27 + (r === 0 ? 0 : random() * .23) :
                           3.68 + (x - 4) * .33 + abs(z) * .14 + random() * .18;
      const geometry = [];
      function shape(pos, dim, tile, axes = identity, tone = 1, delay = 0) {
        geometry.push({pos, dim, tile, axes, tone, delay});
      }
      const top = random() * .10 + .942;
      const orientation = heading(Math.floor(random() * 4) * PI / 2);
      const full = [1, 1, 1];
      const petals =
          (x === -2 && z === 1) || (x === -3 && z === 0) || (x === -2 && z === 2) || (x === 11 && z === -3);
      shape([0, -.5, 0], full, petals ? tiles.petalGrass : tiles.grass, orientation, top);
      for (let d = 0; d < 2 + y; d++) {
        shape([0, -1.5 - d, 0], full, d < 1 + y ? tiles.dirt : tiles.stone, orientation, top);
      }
      const tree = (x === -3 && z === 1) || (x === 12 && z === -4);
      if (tree) {
        cherryTree(shape, left);
      } else if (z !== 0) {
        const flower =
            (x === -2 && z === 1) || (x === 1 && z === -1) || (x === 5 && z === 2) || (x === 11 && z === 2);
        const clear = (!left && abs(z) <= 1) || (x >= 5 && x <= 9 && z < 0) || (x === 1 && z === -2);
        if (flower || (!clear && random() < .25)) {
          const tile = flower ? tiles.flower : tiles.tuft;
          // Keep the near flower below the final two tick markers through the landing.
          const foreground = x === 5 && z === 2;
          const a = (random() - .5) * .24, b = foreground ? .2 : (random() - .5) * .24;
          const scale = foreground ? .65 : flower ? .83 : .79 + random() * .21;
          for (const direction of [-1, 1]) {
            shape([a, scale * .5, b], [.002, scale, scale], tile, heading(PI * .25 * direction), top);
          }
        }
      }
      cells.push({x, y, z, start, geometry});
    }
  }
  return cells;
}

function cherryTree(shape, left) {
  const full = [1, 1, 1];
  for (let i = 0; i < 3; i++) {
    shape([0, .5 + i, 0], full, tiles.log, identity, 1, .05 * i);
  }
  for (const z of [-1, 0, 1]) {
    for (const x of [-1, 0, 1]) {
      const r = abs(x) + abs(z);
      const rotation = heading((x + 2 * z) * PI * .5);
      if (r > 0 && !(x === 1 && z === -1) && !(x !== 0 && z === 1 && !left)) {
        shape([x, 2.5, z], full, tiles.blossom, rotation, .93, .14 + r * .045);
      }
      if (r < 2 || x === -1 && z === -1) {
        shape([x, 3.5, z], full, tiles.blossom, rotation, 1, .27 + r * .045);
      }
    }
  }
}

function landscape(t) {
  world ??= createWorld();
  for (const {x, y, z, start, geometry} of world) {
    if (t <= start) {
      continue;
    }
    for (const {pos, dim, tile, axes, tone, delay} of geometry) {
      const u = clamp((t - start - delay) / .94);
      if (u < .001) {
        continue;
      }
      const rise = 1 - pow(1 - u, 4);
      const scale = .57 + .43 * rise;
      const origin = [x, y - (1 - rise) * 3.2, z];
      const fade = ease(.03, .46, u);
      stage.box(add(origin, mul(pos, scale)), mul(dim, scale), tile, axes, mul(white, fade * tone));
    }
  }
  if (t > 1.55 && t < 5.29) {
    cherryPetals(t - 1.55, [-3, 0, 1]);
  }
  if (t > 11.65 && t < 15.39) {
    cherryPetals(t - 11.65, [12, 0, -4]);
  }
  if (t > 6.02 && t < 6.66) {
    turf(t - 6.02, shift(takeoff, -.175, 0, -.116), false);
  }
  if (t > 7.74 && t < 8.38) {
    turf(t - 7.74, shift(landing, .086, 0, .136), true);
  }
}

function cherryPetals(t, base) {
  const falls=[
    [0,.63,2.1,.38,1.63],
    [.17,-.55,1.83,.52,1.82],
    [.33,.37,2.24,1,1.51],
    [.68,-1.16,1.85,.52,2.81],
    [.87,.51,2.01,-.44,2.31]
  ];
  for (const [i, [start, x, h, z, period]] of falls.entries()) {
    const u = (t - start) / period;
    if (u < 0 || u > 1) {
      continue;
    }
    const spin = i * .93 + u * 7.9;
    const offset = x + .55 * u + .26 * sin(spin);
    const p = shift(base, offset, h * (1 - u), z + .14 * cos(spin) + .33 * u);
    const axis = roll(rotate(heading(spin), sin(2 * spin) * 1.09), .6 * cos(spin));
    const scale = 1 - ease(.84, 1, u);
    stage.box(p, mul([.101, .017, .093], scale), tiles.solid, axis, i % 2 === 0 ? 0xff94aa : 0xffced7);
  }
}

function turf(age, contact, landed) {
  const random = randomSequence(landed ? 314 : 88);
  for (let i = 0; i < 8; i++) {
    const angle = PI * .62 + random() * PI * .86;
    const x = landed ? 1.34 * sin(i * 1.95) : 1.55 * cos(angle);
    const z = 1.94 * sin(angle);
    const y = 1.04 + random() * 1.37;
    const edge = .026 + .039 * random();
    const p = shift(contact, x * age, .024 + y * age - 4.91 * age * age, z * age);
    if (p[1] < 0) {
      continue;
    }
    const axis = rotate(heading(i + age * 7), angle + age * 11);
    stage.box(p, mul([1, .67, .85], edge), tiles.solid, axis, i % 3 === 0 ? 0x845232 : 0x84a045);
  }
}
