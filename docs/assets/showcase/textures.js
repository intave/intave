// Six native-resolution pixel faces per cuboid. Atlas slices are 16px square,
// even for the 3px sleeve and 8px head, so no texel crosses a face boundary.
const tiles = {};
function buildAtlas(gl) {
  const layers = [];
  function material(kind, pixels, paint) {
    const [depth, height, width] = pixels;
    const index = layers.length;
    const sizes =
        [[width, height], [width, height], [depth, height], [depth, height], [width, depth], [width, depth]];
    for (const [side, [w, h]] of sizes.entries()) {
      const layer = new Uint8Array(16 * 16 * 4);
      for (let y = 0; y < h; y++) {
        for (let x = 0; x < w; x++) {
          const color = paint(side, x, y, w, h);
          if (color === null) {
            continue;
          }
          const i = 4 * (16 * y + x);
          layer[i] = color >> 16;
          layer[i + 1] = color >> 8;
          layer[i + 2] = color;
          layer[i + 3] = 255;
        }
      }
      layers.push(layer);
    }
    return {index, kind, pixels};
  }
  tiles.solid = material(0, [1, 1, 1], () => 0xffffff);
  tiles.ember = material(4, [1, 1, 1], () => 0xffffff);
  terrainTextures(material);
  playerTextures(material);
  const bytes = new Uint8Array(layers.length * 1024);
  for (const [i, layer] of layers.entries()) {
    bytes.set(layer, i * 1024);
  }
  const atlas = gl.createTexture();
  gl.bindTexture(gl.TEXTURE_2D_ARRAY, atlas);
  gl.texImage3D(gl.TEXTURE_2D_ARRAY, 0, gl.RGBA8, 16, 16, layers.length, 0, gl.RGBA, gl.UNSIGNED_BYTE, bytes);
  gl.texParameteri(gl.TEXTURE_2D_ARRAY, gl.TEXTURE_MAG_FILTER, gl.NEAREST);
  gl.texParameteri(gl.TEXTURE_2D_ARRAY, gl.TEXTURE_MIN_FILTER, gl.NEAREST);
  return atlas;
}

function terrainTextures(material) {
  const random = randomSequence(91427);
  const cube = (paint, kind = 1) => material(kind, [16, 16, 16], paint);
  const palette = (swatches, value) =>
      swatches[min(swatches.length - 1, Math.floor(clamp(value) * swatches.length))];
  const meadow = [0x4c7036, 0x557638, 0x5d7d3e, 0x658543, 0x698b47, 0x70934a, 0x76994f, 0x7b9f53, 0x83a957];
  const earth = [0x493022, 0x5d402c, 0x704932, 0x80563b, 0x936745, 0x9b7052, 0xa78160, 0xb38a69];
  const pebbles = [0x69625b, 0x736b65, 0x8e8070, 0x957f6c];
  const rock = [0x575958, 0x67696a, 0x727274, 0x7b7b7e, 0x818082, 0x888888, 0x8e8d8a];
  const field = Array.from({length: 256}, () => random());
  function grain(x, y, scale) {
    const u = Math.floor((x + 32) / scale) % 16, v = Math.floor((y + 32) / scale) % 16;
    return field[u + v * 16];
  }
  function dirt(x, y) {
    if (random() < .055) {
      return palette(pebbles, random());
    }
    return palette(earth, .68 * random() + .21 * grain(x, y, 2) + .11 * grain(x, y, 4));
  }
  tiles.dirt = cube((face, x, y) => dirt(x, y));
  tiles.stone = cube(
      (face, x, y) => palette(rock, .22 * random() + .49 * grain(x, y, 2) + .29 * grain(x + 1, y + 1, 4)));
  const fringe = [3, 3, 2, 4, 3, 5, 3, 2, 3, 2, 2, 4, 3, 4, 2, 2];
  function grassBlock(face, x, y) {
    if (face === 5) {
      return dirt(x, y);
    }
    const edge = fringe[(x + face * 7) & 15];
    if (face < 4 && y >= edge) {
      const color = dirt(x, y);
      return y === edge ? shade(color, .74) : color;
    }
    const v = .63 * random() + .21 * grain(x, y, 2) + .16 * grain(x + 1, y, 4);
    return palette(meadow, v - (face < 4 ? y * .068 : 0));
  }
  tiles.grass = cube(grassBlock);
  const bark = [0x20161f, 0x2e1d29, 0x3e2732, 0x462e36, 0x51323a, 0x633f44, 0x6c4a4b];
  const rings = [0x4e3439, 0x92655d, 0xc1917f, 0xe2af98, 0xb67e71, 0xe8b6a1, 0xdd9c86, 0xb07969];
  tiles.log = cube((face, x, y) => {
    if (face >= 4) {
      const d = min(x, y, 15 - x, 15 - y);
      return shade(rings[d], .91 + .14 * random());
    }
    const vertical = .6 * grain(x + face * 13, 0, 1) + .26 * grain(x, y >> 2, 1) + .14 * random();
    return palette(bark, vertical);
  });
  const petals = [0xb85981, 0xcf769b, 0xe582a4, 0xe994b1, 0xf6a3b8, 0xffbccd, 0xffcad8, 0xffd7df, 0xffeee6];
  const buds = [0x534038, 0x677a3d, 0x749c41, 0x8aa35d];
  tiles.blossom = cube((face, x, y) => {
    const cluster = grain(x + face, y + 2 * face, 2);
    const v = random();
    if (v < .035 || (cluster < .19 && v < .21)) {
      return null;
    }
    if (v > .943 || cluster < .043) {
      return palette(buds, random());
    }
    return palette(petals, .53 * random() + .47 * cluster);
  }, 2);
  const blades=[
    '................',
    '................',
    '...........g....',
    '...g.......g....',
    '...g...g..gg....',
    '....g..g..g...g.',
    '.g..g.gg..g..g..',
    '..g.gg.g.g...g..',
    '..g..g.g.g..gg..',
    '...g.g.g.g.gg.g.',
    '.g.gg.gggg.g.g..',
    '..gggggggggg.g..',
    '...gggggggggg...',
    '...ggggggggg....',
    '....gggggggg....',
    '....ggggggg.....'
  ];
  const flowers=[
    '................',
    '................',
    '.......ww.......',
    '......wwww......',
    '.....wwyyww.....',
    '.....wwyyww.....',
    '......wwww......',
    '.......gg.......',
    '........g.......',
    '........g...g...',
    '...g....g..gg...',
    '...gg..gg.gg....',
    '....gg.ggg......',
    '.....gggg.......',
    '.......gg.......',
    '.......gg.......'
  ];
  function sprite(map) {
    return cube((face, x, y) => {
      if (face > 1) {
        return null;
      }
      const ch = map[y][face === 0 ? x : 15 - x];
      if (ch === 'g') {
        return palette(meadow, 1.05 - .058 * y + .48 * (random() - .5));
      }
      if (ch === 'w') {
        return random() < .7 ? 0xfff9f0 : 0xe9e5e3;
      }
      if (ch === 'y') {
        return random() < .5 ? 0xf9bd29 : 0xffdd3e;
      }
      return null;
    }, 2);
  }
  tiles.tuft = sprite(blades);
  tiles.flower = sprite(flowers);
  tiles.petalGrass = cube((face, x, y) => {
    if (face === 4) {
      for (const [u, v] of [[3, 5], [6, 3], [11, 10], [13, 13]]) {
        const d = abs(x - u) + abs(y - v);
        if (d === 0) {
          return 0xfcd27b;
        }
        if (d === 1) {
          return palette(petals, .28 + .69 * random());
        }
      }
    }
    return grassBlock(face, x, y);
  });
}

function shade(color, factor) {
  const scale = x => min(255, Math.round((x & 255) * factor));
  return (scale(color >> 16) << 16) | (scale(color >> 8) << 8) | scale(color);
}

// Luminance of the custom, monochrome skin embedded in PtrBranchingVisualizationTest.
// 255 encodes a transparent texel. Keep both layers of the original 64 x 64 layout.
const recordingSkin = atob(
    '///////////E2MfHx8e4uHV1ip6enp6e///////////////////////l////////////////////////////////////////uMTEx8e2trh1dWSe' +
    'xtienv///////////////////////////////////////////////////////////////6ampseYtoi6dWTGxsbk5Nj/////////////////////' +
    '/////////////////+X///////////////////////+YmJiYmJiIw2SwsMPY9die/////////////////////////////////////+X/5f//////' +
    '////////////////mHmYmJiIsLpkZLDD2NjYnv//////////////////////////////////////5f///////////////////////3l5dXWIiLC6' +
    'ZGSwsMPDw57///////////////////////////////////////////////////////////////95dXWIiKKwumRkUrDDw56e////////////////' +
    '////////////////////////////////////////////////eXWIiKKisLBpaVKwsKurkf//////////////////////////////////////////' +
    '///////////YxLiOjmt5eXV1daKiorCwsLrD5sPDuri4uLjH2MT12P/////////////////////////l////////////5f/lxLi4jmtmZmZ1dY6e' +
    'np6esLCew/XYurrDuLjExNjYxMT////////////////////////l/+X////////////l/7ibeo5rXFxmZY6OsNjDsKWlpdrYsMjIyMPQxMS4xMS4' +
    '////////////////5f///////+X/////5f////////+bjo5rS0tcW3yesMP12LCvr6WlurrI2Nj12NDCuLi4uP//////////////5f/l////////' +
    '////5f/l////////m45ra0s5RFt8nrDY2MOrr6+lpZKSktjD2NDQwrKampv////////////////l///////////////l/////////4qKZFtbOVtb' +
    'fJ6enrCwq6+vnpKSkpHYw8LCwrKyn5qb//////////////////////////////////////////+KdWRkW1tbW2lpaZ6wsKuRkZGRkZGewsKysrKy' +
    'n5+amv//////////////////////////////////////////dXV1ZGRkaWlpaWmwsKurkZGRkZGe2J6fn5+fn5+aior/////////////////////' +
    '//////////////////////////8TMisyGxsbG///////////KysrNDQ3NzQrMisyMisyK///////////LysrKzIrAAD/////////////////////' +
    'EzIrMhsbGxv//////////zQ0KysrKzQ0MjIrMjIrMjL//////////y8rKzIyKwAA/////////////////////xMyKzIbGxsb//////////80Kyu2' +
    'tisrKzIyKzIyKzIy//////////8vmSsyMisAAP////////////////////8TMisyGxUVG///////////NDQ0trYvLy8rMisyMisyK///////////' +
    'Ly8rKzIrAAD///////////////8TExMTEzIrMjIyMjIyKzITKzQ0NDQ0NLa2Ly8vLysrNDQ3NzQ0KysrLy8vLy8vKysrKysrKy8AAP//////////' +
    'IB4eICAeHhMTExMTEx4eIDQ0SUlJNDQrLzQ0Ly8vL0lJV1dJNzRDNC+1LzQ6Oi8vKysrKysvAAD//////////ycwMCcnJyATExMTExMgICc0SVdX' +
    'V1dJNzc3Qzc3Nzc3N5lXV1c3NzRXSUlJNDQvLy8vLy80LwAA//////////8wMCcwMCceExMTExMTHicwN0lJSUlXV1c3mS83NzcvNDQ0SUlJxTc0' +
    'V1cvNDQ6Ly8vLzc3STQAAP//////////HiAgJycnFRMTExMTExUeHkk3NzQ0N5lJSUk0Ly8vK0NDNzdJV1dXSTQ0NDQ0NC8vL7VJSTQ0AAD/////' +
    '/////ycnICcnJx4TExMTExMeHic0KysvLy83Nzc0KysrNzc3N0lXV1dJNDQ0Ly8rKysvLzdJSUk3NAAA//////////8wMDAwMCcgExMTExMTICcw' +
    'KysrKysrKy83NzdJSTc0KysrN0lJNCsrtTQ3NzcvLy8vNDc3NLUAAP//////////FRUVFRUVFRMTExMTExUVFSsrKysrNDQ3N0lXV1dXNzc3NDc3' +
    'KyuZKzdJSTc3NDQvLy80NC83AAD//////////woKCgoKCgoAAAAAAAAKCgovLy8rKzRJSVdXmTc3SUk3N6k0QzQ0Ly9XV1eZmTc0Ly8vNDRJVwAA' +
    '//////////8QEBAQEBAQAAAAAAAAEBAQKysrKys0Lzc3SUk3Ny8vKy8vLy83NzcrV1dJNzcvLy8vNElJmVcAAP//////////EBAQEBAVFQoKCgoK' +
    'ChAQECsyMisrMi8vLy8yKysyMisrMi8vLy8yKysyMisrMisrKysrKzIrAAD//////////xsbGxsbFRUbGxsbGxsbGxsrMjIrKzIrMjIrMisrMjIr' +
    'KzIrMjIrMisrMjIrKzIrKysrKysyKwAA////////////////////////////////////////////////////////////////////////////////' +
    '////////////////////////////////////////////////////////////////////////////////////////////////////////////////' +
    '//////////////////////////////////////////////////////////////////////////////////////8VFf//////////////////////' +
    '//////////////////////////////////////////////////////8y/zL/////Mv8y////////////////////////////////////////////' +
    '////////////////////////////////////////////////////////////////////////////////////////////////////////////////' +
    '////////////////////////////////////////////////////////////////////////////////////MDAn////////////////////////' +
    '/5n///////////////////////////////////////////////////8gIP////////////////////////+Z////////////////////////////' +
    '////////////////////////////////////////////////////////////////////////////////////////////////////////////////' +
    '////MDAw/////////////////////////////////////////////7U0Nzc3//////////+1//////////////8VFf//Ff//////////////////' +
    '/////////////////////////////////////////////////////////////////woK////////Cgr/////////////////////////////////' +
    'V1dXmZk3////////SVf//////////////////////////////////////////////////////////////////1f//zc3L////////5lX////////' +
    '////////////FRX//////////////////zL/////Mv///////zL/////Mv///////////////////////////////////////xUV////////////' +
    '//////8y/zIy/zL///////8y/zIy/zL///////////////////////////////////////////////////////////8yKzITGxsbG///////////' +
    'Ly83KzIrAAD/////////////////////////////////////////////////////MisyExsbGxv//////////y8vNysyMgAA////////////////' +
    '/////////////////////////////////////zIrMhMbGxsb//////////8vL5krMjIAAP//////////////////////////////////////FRX/' +
    '//////////8yKzITGxUVG///////////Ly8vKzIrAAD///////////////////////////////8y/zL///////8y/zIyMjIyMisyExMTExMTMisy' +
    'Ly8vLy8vLy+ZNzc3Ly8AAP//////////////////////////////////////////ExMTExMeHiAgHh4gIB4eEy8vLy8vLy8vLy80NJkvAAD/////' +
    '/////////////////////////////////////xMTExMTICcwMDAwMDAnIBMvLy8vL7U3NysrLy8vLwAA////////////////////////////////' +
    '//////////8TExMTEx4eJycnJycnHh4TLy8vLzRJSUk3Nzc3Ly8AAP//////////////////////////////////////////ExMTExMVHicnJyAe' +
    'Hh4VEy8vNzc3N0lJSbVJNy8vAAD//////////////////////////////zAwMP///////xMTExMTICcwMDAnJycgIBM0NzQ0NDc3NzdJSUk3NAAA' +
    '//////////////////////////////////8g//////8TExMTEx4nJycnICAgHh4TNzQ0Ly80NDQ3NysrKzcAAP///////zQ0NzcrK///////////' +
    '//8V//8VFf//////ExMTExMVFRUVFRUVFRUVE0k0Ly8vLzQ0Ly80NLVJAAD///////////////////////////8KCv///////woK/wAAAAAACgoK' +
    'CgoKCgoKCgA3NC8vLzSZmTdJV1dXNwAA//////80mZk3SVdXV/////////////////////////8AAAAAABAQEBAQEBAQEBAANC8vLy80Nzc3SUlJ' +
    'NzcAAP//////NDc3//9JSTf//////////xUV////////////CgoKCgoVFRAQEBAQEBAQCisrKysrMisrMjIrKzIrAAD/////////////////////' +
    '//////8VFf///////////xsbGxsbFRUbGxsbGxsbGxsrKysrKzIrKzIyKysyKwAA/////////////////////w==');

function playerTextures(material) {
  const palette = {
    h: 0x32232a,
    n: 0x1d1922,
    b: 0x503739,
    k: 0x2a2029,
    s: 0xe9aa82,
    l: 0xffc399,
    t: 0xc98667,
    d: 0xad634f,
    w: 0xfff8ef,
    y: 0xe68c24,
    r: 0xc51f29,
    R: 0xe3302a,
    u: 0x7d1422,
    m: 0x152338,
    M: 0x1c3455,
    j: 0x244578,
    J: 0x365583,
    i: 0x21768e,
    I: 0x37bbcb,
    e: 0x14648b,
    v: 0x24364e,
    a: 0x404552,
    A: 0x969da8
  };
  const hair=[
    '........','........','........','..s...t.',
    'twksskwt','swyssyws','tsssssst','urrrrrru'
  ];
  const hood=[
    'JJJJjjjJ','jmnnnnmj','jhbnhhhj','jhssthsm',
    'MwksskwM','MwIssIwM','mtsssstm','jmMMMMmj'
  ];
  const torso=[
    'urrrrrru','rRRRrrRu','urrruuru','.uuuuu..',
    '..A..A..','..A..A..','..w..A..','.....w..',
    '..aaaa..','.a....a.','.a....a.','........'
  ];
  const jersey=[
    'MjiiiiJM','jMIIIIej','jjmeemjj','MjwmmwjM',
    'JjIjJIjJ','jjIjJIjj','jjjjjjjj','jJJjjJjj',
    'jmmMMmmj','jmMMMMmj','jjjjjjjj','MmmmmmMM'
  ];
  const pieces=[
    // name, local depth, height, width, base and second-layer UV origins
    ['head',8,8,8,0,0,32,0],
    ['body',4,12,8,16,16,16,32],
    ['rightArm',4,12,3,40,16,40,32],
    ['leftArm',4,12,3,32,48,48,48],
    ['rightLeg',4,12,4,0,16,0,32],
    ['leftLeg',4,12,4,16,48,0,48]
  ];
  function pixel(u, v, depth, height, width, side, x, y) {
    const row = side >= 4 ? v : v + depth;
    const column = u + [depth, width + depth * 2, 0, width + depth, depth, width + depth][side];
    return recordingSkin.charCodeAt((row + y) * 64 + column + x);
  }
  function skin(blue) {
    const result = {};
    for (const [name, d, h, w, u, v, u2, v2] of pieces) {
      const head = name === 'head';
      const body = name === 'body';
      const arm = name.endsWith('Arm');
      const detail = blue ? palette.I : palette.r;
      const dim = [d, h, w];
      result[name] = [false, true].map(outer => material(3, dim, (face, x, y, width) => {
        const level = pixel(u, v, d, h, w, face, x, y);
        const outerLevel = pixel(u2, v2, d, h, w, face, x, y);
        const speckle = ((x * 7 + y * 13 + face * 13 + x * y * 3) % 11) / 10;
        const shadeBy = .93 + speckle * .11;
        const front = face === 0;
        const vertical = face < 4;
        const hairColor = level => shade(0xe2e4e9, .366 + .69 * level / 245);
        if (head) {
          if (outer) {
            if (front) {
              const strand = (blue ? ['xxxxxxxx', 'xx....xx', 'x..xx..x', 'x...x..x'] :
                                     ['.x..xx.x', 'xxx..xxx', '..xxx..x', 'xx..xx..'])[y];
              if ((y < 4 && strand[x] === 'x') || (blue && (x === 0 || x === 7 || y >= 7))) {
                return blue ? shade(palette[hood[y][x]], 1.08) : hairColor(level);
              }
            } else if (blue) {
              if (vertical && y > 5) {
                return null;
              }
              if (face === 5) {
                return null;
              }
              if ((face === 2 || face === 3) && x === (face === 2 ? 6 : 1) && y > 2) {
                return shade(detail, shadeBy);
              }
              return shade(y < 2 || face === 4 ? palette.J : palette.j, shadeBy);
            } else if (face === 4) {
              return hairColor(outerLevel < 255 ? outerLevel : level);
            } else if (face !== 5 && (outerLevel < 255 || y < 2)) {
              return hairColor(outerLevel < 255 ? outerLevel : level);
            }
            return null;
          }
          if (front) {
            const code = (blue ? hood : hair)[y][x];
            if (code !== '.') {
              return palette[code];
            }
          }
          if (blue) {
            return shade(face === 5 ? palette.m : palette.M, shadeBy);
          }
          if (face === 5) {
            return palette.u;
          }
          if (face === 2 || face === 3) {
            const fromFront = face === 2 ? 7 - x : x;
            if (fromFront <= 1 && y >= 4) {
              return y === 7 ? palette.r : palette.s;
            }
            if ((fromFront === 2 || fromFront === 3) && y === 5) {
              return palette.t;
            }
            if (fromFront < 4 && y === 6) {
              return palette.d;
            }
          }
          return hairColor(level);
        }
        const ink = shade(0x30313a, .51 + min(1.48, level / 52));
        if (body) {
          if (front) {
            const code = (blue ? jersey : torso)[y][x];
            if (outer) {
              if (y <= 1 || (y === 2 && x > 0 && x < 7)) {
                return palette[code];
              }
              return null;
            }
            if (code !== '.') {
              return palette[code];
            }
          }
          if (vertical && y <= 2) {
            return shade(
                blue ? (y === 1 ? palette.I : palette.i) : (y === 1 ? palette.R : palette.r), shadeBy);
          }
          if (face === 4) {
            return blue ? palette.i : palette.u;
          }
          if (outer) {
            if (!blue && face === 1 && y < 6 && x > 1 && x < 6 && y < 8 - x) {
              return shade(y === 3 ? palette.r : palette.u, shadeBy);
            }
            return outerLevel === 255 ? null : shade(blue ? palette.J : ink, .95);
          }
          return blue ? shade(palette.j, shadeBy) : ink;
        }
        if (arm) {
          const stripe = vertical && ((y === 4) || (y === 5 && blue));
          if (outer) {
            if (stripe) {
              return shade(y === 4 ? detail : palette.i, shadeBy);
            }
            if (vertical && y === 9) {
              return blue ? palette.w : palette.a;
            }
            if (vertical && y >= 9 || face === 5) {
              return null;
            }
            if (outerLevel === 255) {
              return null;
            }
            return blue ? shade(palette.J, shadeBy) : shade(ink, 1.1);
          }
          if (face === 5 || (vertical && y > 9)) {
            return shade(blue ? palette.t : palette.s, shadeBy);
          }
          if (stripe) {
            return detail;
          }
          if (blue) {
            return shade(y > 5 ? palette.M : palette.j, shadeBy);
          }
          return ink;
        }
        const innerSeam = front && x === (name === 'rightLeg' ? width - 1 : 0) ||
            face === 1 && x === (name === 'rightLeg' ? 0 : width - 1);
        const clothShade = shadeBy * (innerSeam ? .74 : 1);
        if (outer) {
          if (vertical && y === 9) {
            return shade(detail, clothShade);
          }
          return null;
        }
        if (face === 5) {
          return palette.A;
        }
        if (vertical && y === 11) {
          return shade(palette.w, clothShade);
        }
        if (vertical && y > 8) {
          return shade(blue ? palette.j : palette.a, clothShade);
        }
        const fold = front && (y === 5 && x !== 0 || y === 6 && x === 0) || face === 1 && y === 6;
        const denim = blue ? palette.v : shade(ink, .83);
        return shade(denim, clothShade * (fold ? 1.27 : 1));
      }));
    }
    return result;
  }
  tiles.lead = skin(false);
  tiles.rival = skin(true);
}
