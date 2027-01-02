// Line work is composed at 1920 x 1080 in the same camera as the 3D pass.
const ice = '#a4d8ff', gold = '#ffd480', hot = '#ff5146', paper = '#fff9eb';
const screen = p => stage.project(p);
const offset = (p, x, y) => [p[0] + x, p[1] + y];

function line(points, color, weight, opacity, dash = []) {
  if (opacity <= .001 || points.length < 2) {
    return;
  }
  ctx.globalAlpha = clamp(opacity);
  ctx.strokeStyle = color;
  ctx.lineWidth = weight;
  ctx.setLineDash(dash);
  ctx.beginPath();
  ctx.moveTo(...points[0]);
  for (let i = 1; i < points.length; i++) {
    ctx.lineTo(...points[i]);
  }
  ctx.stroke();
  ctx.setLineDash([]);
}

function dotAt(p, r, color, alpha, ring = 0) {
  if (alpha <= .001 || r <= 0) {
    return;
  }
  ctx.globalAlpha = clamp(alpha);
  ctx.beginPath();
  ctx.arc(...p, r, 0, 2 * PI);
  if (ring > 0) {
    ctx.strokeStyle = color;
    ctx.lineWidth = ring;
    ctx.stroke();
  } else {
    ctx.fillStyle = color;
    ctx.fill();
  }
}

function lightAt(p, r, color, alpha) {
  if (alpha < .001) {
    return;
  }
  const grad = ctx.createRadialGradient(...p, 0, ...p, r);
  grad.addColorStop(0, color);
  grad.addColorStop(1, color + '00');
  dotAt(p, r, grad, alpha);
}

function pulse(p, t, start, color, r = 54) {
  const d = clamp((t - start) / .48);
  if (d > 0 && d < 1) {
    const power = ease(0, .091, d) * (1 - d);
    lightAt(p, r * 1.6, color, .68 * power);
    dotAt(p, 7 + r * (1 - pow(1 - d, 3)), color, power, 3 - d);
  }
}

function hitboxCorners(p) {
  return Array.from(
      {length: 8}, (_, i) => screen(shift(p, (i & 1) ? .3 : -.3, (i & 2) ? 1.8 : 0, (i & 4) ? .3 : -.3)));
}

function hitbox(p, color, alpha, weight = 1.8, brackets = false) {
  if (alpha < .005) {
    return;
  }
  const corners = hitboxCorners(p);
  for (let i = 0; i < 8; i++) {
    for (const axis of [1, 2, 4]) {
      if ((i & axis) !== 0) {
        continue;
      }
      const a = corners[i], b = corners[i | axis];
      line([a, b], color, weight, alpha * ((i & 4) ? 1 : .55));
      if (brackets) {
        const extent = min(.35, 16 / Math.hypot(a[0] - b[0], a[1] - b[1]));
        line([a, blend(a, b, extent)], color, weight * 2.15, alpha);
        line([b, blend(b, a, extent)], color, weight * 2.15, alpha);
      }
    }
  }
}

function interpolatePath(path, f) {
  const i = min(path.length - 2, Math.floor(f)), u = f - i;
  const a = path[i], b = path[i + 1];
  const lo = path[i - 1] ?? subtract(mul(a, 2), b);
  const hi = path[i + 2] ?? subtract(mul(b, 2), a);
  // The floor clips the last falling tick. Keep the incoming velocity up to
  // contact, then let the remaining horizontal displacement finish on foot.
  const lastTick = path.length === flight.length && path.at(-1)[1] === 0;
  const p = a.map((v, j) => {
    const next = lastTick && i === 10 && j === 1 ? b[1] + (b[1] - v - .08) * .98 : hi[j];
    return mix(v, b[j], ease(0, 1, u)) + u * (1 - u) * ((1 - u) * (b[j] - lo[j]) - u * (next - v)) * .5;
  });
  if (lastTick && i === 11) {
    p[1] = max(0, a[1] + (a[1] - lo[1] - .035 - .035 * u) * u);
  }
  return p;
}

const routePoint = p => screen(shift(p, 0, .045, 0));
const alternative = '#93c8ff';
// Separate heights at takeoff so the grounded predictions stay on the
// floor. Measure the horizontal spread around each set's coasting motion.
const movementBranches = recordedTicks.map(({moves, selected}, i) => {
  const choices = moves.map(v => add(flight[i], v));
  const unique = new Map(choices.map(p => [p.join(','), p]));
  unique.set(choices[selected].join(','), choices[selected]);
  const volumes = [...unique.values()];
  const paths = [];
  for (const height of new Set(choices.map(p => p[1]))) {
    const group = choices.filter(p => p[1] === height);
    const center = mul(group.reduce(add, zero), 1 / group.length);
    const radius = max(...group.map(p => Math.hypot(...subtract(p, center))));
    for (const position of volumes) {
      if (position[1] !== height) {
        continue;
      }
      // Merge sub-pixel physics variants, keeping the recorded choice.
      const duplicate = paths.findIndex(path => Math.hypot(...subtract(position, path.position)) < .001);
      const [x, , z] = mul(subtract(position, center), radius > 0 ? 1 / radius : 0);
      const path = {position, x, z};
      if (duplicate < 0) {
        paths.push(path);
      } else if (position === choices[selected]) {
        paths[duplicate] = path;
      }
    }
  }
  // Choose destinations once in world space. Only the unused alternatives
  // are spread out for legibility as the camera turns side-on.
  const target = flight[i + 1];
  const winner = paths.find(p => p.position === choices[selected]);
  const spread = mix(.145, .815, ease(0, recordedTicks.length - 1, i));
  for (const path of paths) {
    path.grounded = i === 0 && path.position[1] === 0;
    path.prominent = !path.grounded && (abs(path.z) > .94 || path === winner);
    if (path === winner) {
      path.end = target;
    } else if (path.grounded) {
      path.end = path.position;
    } else {
      const along = .061 * (path.x - winner.x);
      const side = path.z - winner.z;
      path.end = shift(target, along + spread * side, 0, .72 * side);
    }
  }
  return {choices, selected, volumes, paths, winner, target};
});

function tickPath(i, amount) {
  const count = 16;
  return Array.from(
      {length: count + 1}, (_, j) => routePoint(interpolatePath(flight, i + amount * j / count)));
}

function travelled(tick, fade) {
  const trail = [];
  for (let i = 0; i < tick; i++) {
    trail.push(...tickPath(i, min(1, tick - i)));
  }
  line(trail, '#261905', 6.8, .76 * fade);
  line(trail, gold, 4.12, .87 * fade);
  line(trail, '#fff9e2', 1.52, fade * .4);
  for (let i = 0; i <= tick; i++) {
    const position = routePoint(flight[i]);
    const shine = 1 - ease(i, i + 1.18, tick);
    lightAt(position, 21 + shine * 12, gold, fade * (.14 + .26 * shine));
    dotAt(position, 5.3 + 2.8 * shine, gold, fade);
    dotAt(position, 3.25, paper, shine * fade);
    dotAt(position, 9.5 + 9 * (1 - shine), gold, shine * fade * .63, 1.65);
  }
}

function fillFace(corners, face, color, alpha) {
  ctx.globalAlpha = clamp(alpha);
  ctx.fillStyle = color;
  ctx.beginPath();
  for (const k of face) {
    ctx.lineTo(...corners[k]);
  }
  ctx.fill();
}

// Project the same posed cuboids as the 3D pass. Keep the forecasts
// behind the player and let the paths show through near the boots.
function maskPlayer(t, hero) {
  ctx.save();
  ctx.globalCompositeOperation = 'destination-out';
  const foot = routePoint(hero)[1];
  const mask = ctx.createLinearGradient(0, foot - 142, 0, foot - 34);
  mask.addColorStop(0, '#000');
  mask.addColorStop(1, '#00000038');
  const actor = courierPose(t, hero, targetPosition(t));
  drawPlayer(tiles.lead, actor, (layers, frame, center) => {
    const half = layers[0].pixels.map(n => (n + .22) * px * .5);
    const corners = Array.from({length: 8}, (_, k) => {
      const local = half.map((s, i) => (k & (1 << i)) ? s : -s);
      return screen(transform(center, frame, local));
    });
    for (const face of [[0, 1, 3, 2], [4, 5, 7, 6], [0, 2, 6, 4], [1, 3, 7, 5], [0, 4, 5, 1], [2, 6, 7, 3]]) {
      fillFace(corners, face, mask, 1);
    }
  });
  ctx.restore();
}

function predictedHitbox(position, color, alpha, weight) {
  const c = hitboxCorners(position);
  fillFace(c, [0, 1, 5, 4], color, .29 * alpha);
  fillFace(c, [4, 5, 7, 6], color, .054 * alpha);
  fillFace(c, [2, 3, 7, 6], color, .089 * alpha);
  // Keep the feet and crown crisp, with quieter overlapping verticals.
  for (const k of [0, 1, 4, 5]) {
    const a = c[k], b = c[k + 2];
    const grad = ctx.createLinearGradient(...a, ...b);
    for (const [u, opacity] of [[0, 'ed'], [.11, '94'], [.48, '36'], [.81, '67'], [1, 'c4']]) {
      grad.addColorStop(u, color + opacity);
    }
    line([a, b], grad, weight, alpha * (k >= 4 ? 1 : .53));
  }
  for (const k of [0, 2]) {
    line([c[k], c[k + 1], c[k + 5], c[k + 4], c[k]], color, weight, alpha * (k === 0 ? .97 : .66));
  }
}

function pathSection(path, progress) {
  const s = progress * (path.length - 1);
  const j = min(path.length - 2, Math.floor(s));
  return [...path.slice(0, j + 1), blend(path[j], path[j + 1], s - j)];
}

function forecast(t, clock, hero) {
  if (clock <= -1 || clock >= movementBranches.length) {
    return;
  }
  const i = max(0, Math.floor(clock));
  const {paths, target, winner} = movementBranches[i];
  const phase = clock - i;
  const incoming = i === 0 ? ease(-1, -.41, phase) : ease(.012, .138, phase);
  const picked = i === 0 ? ease(-.26, -.005, phase) : ease(.342, .462, phase);
  const visible = incoming * (1 - ease(.44, .845, phase));
  const start = flight[i];
  const path = tickPath(i, 1);
  const point = path.at(-1);
  const split = i === 0 ? ease(-1, -.38, phase) : ease(.005, .296, phase);
  if (visible > .001) {
    for (const branch of paths) {
      const {end, prominent, grounded} = branch;
      const selected = branch === winner;
      const alpha = visible * (selected ? 1 - picked : 1) * (grounded ? .42 : 1);
      if (prominent) {
        predictedHitbox(end, alternative, alpha * .95, 2.77);
      } else {
        const c = hitboxCorners(end);
        line([c[0], c[1], c[5], c[4], c[0]], alternative, 1.63, .18 * alpha);
      }
      const curve = selected ? path : Array.from({length: 17}, (_, j) => {
        const u = j / 16;
        return routePoint(
            shift(blend(start, end, u), 0, .085 * u * (1 - u), .5 * (ease(0, 1, u) - u) * branch.z));
      });
      const p = curve.at(-1);
      const trace = pathSection(curve, split);
      line(curve, '#041220', 6, alpha * .62);
      line(curve, ice, prominent ? 3.9 : 2.55, alpha * (prominent ? .95 : .63));
      line(trace, ice, prominent ? 4.7 : 3.1, alpha * sin(PI * split));
      dotAt(p, 7, '#061123', alpha);
      dotAt(p, prominent ? 6.7 : 4.7, ice, alpha);
    }
    maskPlayer(t, hero);
  }
  // Fade the last confirmed box in place, only after the actor reaches it.
  if (i > 0 && phase < .237) {
    const decay = 1 - ease(.019, .237, phase);
    predictedHitbox(start, gold, .62 * decay, 2.8);
    hitbox(start, gold, .98 * decay, 2.37, true);
  }
  if (picked > 0) {
    predictedHitbox(target, gold, picked * .62, 2.8);
    hitbox(target, gold, picked * .98, 2.37, true);
    line(path, '#291907', 8, picked * .74);
    line(path, gold, 5.1, picked);
    line(path, paper, 1.72, picked * .82);
    const approach = ease(.4, .99, phase);
    lightAt(point, 36, gold, picked * (.34 + .3 * approach));
    dotAt(point, 14 - 6 * approach, gold, picked * .95, 2.8);
    dotAt(point, 4.4, paper, picked);
  }
}

function movement(t, hero) {
  const tick = playerTick(flightTick(t));
  const takeoffTime = 6.02, landingTime = 7.84;
  const fade = during(t, 3.14, 3.8, 7.99, 8.52);
  const clock = t < takeoffTime ? -flightTick(2 * takeoffTime - t) : tick;
  forecast(t, clock, hero);
  hitbox(hero, ice, fade * .88 * (1 - ease(-1, -.24, clock)), 1.9, true);
  if (tick >= movementBranches.length) {
    const settle = 1 - ease(landingTime, 7.99, t);
    if (settle > 0) {
      predictedHitbox(hero, gold, .62 * settle, 2.8);
    }
    hitbox(hero, gold, fade * (.95 + .03 * settle), 2.17 + .2 * settle, true);
  }
  const on = during(t, 3.72, 4.08, landingTime, 8.14);
  const foot = routePoint(t < landingTime ? hero : landing);
  lightAt(foot, 41, gold, .57 * on);
  if (t >= landingTime) {
    pulse(foot, t, landingTime, gold, 52);
  }
  if (tick > 0) {
    travelled(tick, fade);
  }
  dotAt(foot, 8, gold, on);
  dotAt(foot, 4, paper, on);
}

function reach(t, {hero, target, eye}) {
  const alpha = during(t, 9.04, 9.68, 12.01, 12.5);
  const limit = 3;
  const approach = ease(9.46, 10.41, t);
  const fail = ease(11.19, 11.47, t);
  const touch = [target[0] - .3, target[1] + 1.22, target[2]];
  const origin = shift(hero, 0, 1.62, 0);
  const delta = add(touch, mul(origin, -1));
  const span = Math.hypot(...delta);
  const axis = unit(delta);
  const edge = add(origin, mul(axis, limit));
  const impact = screen(touch);
  const boundary = screen(edge);
  const ray = screen(eye);
  const end = screen(span < limit ? touch : edge);
  const sweep = ease(9.05, 9.95, t);
  const outside = ease(limit, limit + .32, span);
  const reachPoint = (angle, r, h) => screen(shift(hero, r * cos(angle), h, r * sin(angle)));
  const arc = [];
  for (let i = -48; i <= 48; i++) {
    const a = i / 48 * .48 * sweep;
    arc.push(reachPoint(a, limit, .024));
  }
  line(arc, ice, 2.3, alpha * .72);
  for (let i = -6; i <= 6; i++) {
    const a = i * .077;
    const mark = r => reachPoint(a, r, .024);
    const length = i % 3 === 0 ? .077 : .039;
    line([mark(limit - length), mark(limit + length)], ice, 2.3,
        alpha * ease(abs(a), abs(a) + .04, sweep * .51));
  }
  const lock = alpha * ease(9.12, 9.68, t);
  hitbox(target, ice, lock * (1 - .39 * fail), 2.1, true);
  const drawTo = blend(ray, end, approach);
  line([ray, drawTo], '#151719', 7, .48 * alpha);
  line([ray, drawTo], gold, 3.6, alpha);
  for (let i = 2; i <= 12; i++) {
    const d = i * .25;
    if (d > min(span, limit) * approach) {
      continue;
    }
    const tick = screen(add(origin, mul(axis, d)));
    const pt = blend(ray, end, (tick[0] - ray[0]) / (end[0] - ray[0]));
    const h = (i % 4 === 0) ? 12 : 4;
    line([offset(pt, 0, -h), offset(pt, 0, h)], gold, i % 4 === 0 ? 2.8 : 1.75, alpha);
  }
  dotAt(ray, 5, gold, alpha);
  lightAt(drawTo, 43, gold, alpha * .48);
  dotAt(drawTo, 6.6, paper, alpha * approach);
  pulse(impact, t, 10.39, gold);
  if (outside > 0) {
    // A few columns of points lift the floor scale to the ray's cut-off.
    const tint = fail > .01 ? hot : ice;
    const rise = ease(10.73, 11.25, t);
    for (let i = -9; i <= 9; i++) {
      const a = i * .036;
      const column = alpha * outside * (1 - abs(i / 10));
      for (let j = 1; j <= 16; j++) {
        const v = j / 16;
        const p = reachPoint(a, mix(limit, edge[0] - hero[0], v), mix(.024, edge[1], v));
        const active = column * ease(v * .77, .22 + v * .77, rise);
        const intensity = ease(11.39, 11.52, t) * (1 - ease(11.6, 11.97, t));
        dotAt(p, j === 16 ? 3.2 : 1.75, ice, active * (1 - intensity) * (j === 16 ? .71 : .34));
        dotAt(p, j === 16 ? 3.2 : 2.1, tint, active * intensity * (j === 16 ? .95 : .64));
      }
    }
    const foot = screen([edge[0], .024, edge[2]]);
    line([boundary, foot], ice, 1.9, alpha * outside * .72, [6, 8]);
    line([offset(boundary, 0, -36), offset(boundary, 0, 36)], gold, 4, alpha * outside);
    line([offset(boundary, 0, -36), offset(boundary, 0, 36)], hot, 6.6, alpha * fail);
    line([boundary, blend(boundary, impact, fail)], hot, 4.8, alpha * outside, [11, 8]);
    lightAt(boundary, 57, hot, alpha * fail * .53);
    dotAt(impact, 7, hot, alpha * fail, 3);
    dotAt(boundary, 9, hot, alpha * fail);
    pulse(boundary, t, 11.47, hot, 57);
  }
}


// Illustrative aim samples and inference, independent of any deployed weights.
function aimSample(t) {
  const first = during(t, 12.65, 13.16, 13.32, 13.425);
  const second = during(t, 13.58, 13.99, 14.06, 14.165);
  const third = during(t, 14.62, 14.91, 15.01, 15.115);
  const lag = .265 * first + .226 * second + .23 * third;
  const error = .285 * first - .256 * second + .215 * third - .3 * (1 - ease(12.43, 12.83, t));
  const delayed = faceCenter(t - lag);
  return shift(delayed, 0, error, -.29 * first + .092 * second - .104 * third);
}

const snapTimes = [13.3725, 14.1125, 15.0625];

function aimAngles(t) {
  const [x, y, z] = subtract(aimSample(t), shift(stand, 0, 1.62, 0));
  return [Math.atan2(z, x), Math.atan2(-y, Math.hypot(x, z))];
}

function aimSpeed(t) {
  const a = aimAngles(t - .0125), b = aimAngles(t + .0125);
  return Math.hypot(b[0] - a[0], b[1] - a[1]) / .025;
}

// A schematic with three angular speed samples per correction. Highlight
// the rising and falling slopes and then compare across corrections.
function sampleNetwork() {
  const inputs = [], slope = [], pairs = [], links = [];
  function neuron(x, y, value) {
    return {p: [x, 455 + y], value: clamp(value)};
  }
  for (const [i, t] of snapTimes.entries()) {
    const sample = [-.075, 0, .075].map((dt, j) => {
      const speed = aimSpeed(t + dt) / 3.6;
      return {...neuron(902, (i - 1) * 223 + (j - 1) * 59, speed), time: t + dt, world: aimSample(t + dt)};
    });
    inputs.push(...sample);
    const peak = sample[1];
    for (const [j, end] of [sample[0], sample[2]].entries()) {
      const node = neuron(1178, (i - 1) * 188 + (j - .5) * 88, (peak.value - end.value) * 1.25);
      slope.push(node);
      links.push([0, end, node, .48 * node.value], [0, peak, node, node.value]);
    }
  }
  for (let i = 0; i < 3; i++) {
    const pair = slope.filter((v, j) => Math.floor(j / 2) !== i);
    const strength = pair.reduce((sum, node) => sum + node.value, 0) / pair.length;
    const node = neuron(1442, (i - 1) * 151, strength);
    pairs.push(node);
    for (const from of slope) {
      links.push([1, from, node, pair.includes(from) ? from.value * strength : 0]);
    }
  }
  const score = pairs.reduce((sum, node) => sum + node.value, 0) / pairs.length;
  const result = neuron(1683, 0, score);
  for (const a of pairs) {
    links.push([2, a, result, a.value]);
  }
  return {layers: [inputs, slope, pairs, [result]], links, result};
}
const network = sampleNetwork();

function crosshair(p, c, a, size = 1) {
  for (const [x, y] of [[1, 0], [0, 1], [-1, 0], [0, -1]]) {
    const ticks = [offset(p, x * 11 * size, y * 11 * size), offset(p, x * 32 * size, y * 32 * size)];
    line(ticks, '#070d14', 8, .72 * a);
    line(ticks, c, 4.2, a);
  }
  dotAt(p, 3.8, c, a);
}

function sampleTrail(t) {
  const trace = [];
  const now = min(t, 15.16);
  const step = .025;
  const end = 1 - ease(15.15, 15.64, t);
  const fade = ease(12.54, 12.83, t) * end;
  if (fade < .001) {
    return;
  }
  // Keep the samples fixed to the clock, independent of the display frame rate.
  for (let i = Math.ceil(max(12.54, now - 2.1) / step); i * step < now; i++) {
    const s = i * step;
    const alpha = fade * (.22 + .78 * ease(now - .64, now, s)) * ease(now - 2.1, now - 1.6, s);
    const p = screen(aimSample(s));
    if (trace.length) {
      line([trace.at(-1), p], gold, 2.55, alpha * .8);
    }
    if (i % 2 === 0) {
      dotAt(p, 4.2, gold, alpha);
    }
    trace.push(p);
  }
  if (trace.length) {
    line([trace.at(-1), screen(aimSample(now))], gold, 2.6, fade);
  }
}

function drawInputs(t) {
  for (const [i, node] of network.layers[0].entries()) {
    const s = node.time;
    const start = 15.16 + .014 * i;
    const move = ease(start, start + .59, t);
    const alpha = ease(s - .022, s + .02, t);
    if (move >= 1 || alpha <= .001) {
      continue;
    }
    const source = screen(node.world);
    const p = blend(source, node.p, move);
    const bow = sin(move * PI) * (Math.floor(i / 3) - 1) * 106;
    p[1] += bow;
    const size = 4.5 + node.value * 2;
    const power = (.47 + .53 * during(t, s, s + .055, s + .2, s + .68)) + .53 * ease(15.02, 15.29, t);
    lightAt(p, 23 + 10 * node.value, gold, .42 * alpha * power);
    dotAt(p, size * (1 + move * .3), gold, alpha * power);
    dotAt(p, size * .52, paper, alpha * power);
  }
}

function inference(t, origin) {
  const enter = ease(15.12, 15.86, t);
  const result = ease(16.57, 16.79, t);
  const dim = ctx.createLinearGradient(492, 0, 1260, 0);
  dim.addColorStop(0, '#00000000');
  dim.addColorStop(.58, '#000000c4');
  dim.addColorStop(1, '#000000ff');
  ctx.globalAlpha = enter;
  ctx.fillStyle = dim;
  ctx.fillRect(0, 0, 1920, 1080);
  const times = [15.81, 16.11, 16.41, 16.69];
  const out = network.result.p;
  for (const [layer, from, to, strength] of network.links) {
    const a = from.p, b = to.p;
    const grow = ease(15.46 + layer * .123, 15.94 + layer * .123, t);
    const u = ease(times[layer] - .03, times[layer + 1], t);
    line([a, blend(a, b, grow)], ice, 1.85, .29 * grow);
    if (strength > 0 && u > 0) {
      const col = layer === 2 ? hot : gold;
      const p = blend(a, b, u);
      const pulse = sin(PI * u);
      line([a, p], col, 2.25, strength * (.5 + .32 * pulse));
      lightAt(p, 27, col, pulse * .54);
      dotAt(p, 5.1, paper, pulse * .99);
    }
  }
  for (const [j, layer] of network.layers.entries()) {
    const show = ease(15.34 + j * .12, 15.79 + j * .12, t);
    for (const [i, node] of layer.entries()) {
      const {p, value} = node;
      const on =
          j === 0 ? ease(15.68 + .014 * i, 15.75 + .014 * i, t) : ease(times[j] - .125, times[j] + .015, t);
      const power = on * (.17 + .83 * value);
      const radius = j === 3 ? 17 : 11;
      const color = j === 3 ? hot : gold;
      dotAt(p, (radius + 1) * show, '#06101a', show);
      dotAt(p, radius * show, ice, .7 * show, 2);
      dotAt(p, 3.7, ice, show);
      if (on > 0) {
        dotAt(p, radius, color, power, 2.85);
        lightAt(p, 42, color, .33 * power);
        dotAt(p, 3.25 + radius * .42 * power, color, on);
        dotAt(p, 3.4, paper, power);
      }
    }
  }
  drawInputs(t);
  dotAt(out, 33, hot, result, 2.8);
  pulse(out, t, 16.653, hot, 64);
  pulse(origin, t, 16.804, hot, 85);
}

function aim(t) {
  const show = ease(12.55, 12.95, t);
  const current = screen(aimSample(t));
  const result = ease(16.723, 16.863, t);
  sampleTrail(t);
  if (t > 15.12) {
    inference(t, current);
  } else {
    drawInputs(t);
  }
  for (const time of snapTimes) {
    const u = clamp((t - time - .042) / .28);
    if (u > 0 && u < 1) {
      dotAt(current, 23 + u * 41, gold, (1 - u) * .74, 2.8);
    }
  }
  crosshair(current, paper, show * (1 - result));
  crosshair(current, hot, result);
  if (result > 0) {
    for (const x of [-1, 1]) {
      for (const y of [-1, 1]) {
        const edge = 81 - 25 * result;
        line(
            [
              offset(current, x * (edge - 17), y * edge), offset(current, x * edge, y * edge),
              offset(current, x * edge, y * (edge - 17))
            ],
            hot, 4.7, result);
      }
    }
  }
}

function diagnostics(t, actors) {
  ctx.save();
  ctx.lineCap = 'round';
  ctx.lineJoin = 'round';
  if (t > 3.1 && t < 8.53) {
    movement(t, actors.hero);
  }
  if (t > 9 && t < 12.51) {
    reach(t, actors);
  }
  if (t > 12.55) {
    aim(t);
  }
  ctx.restore();
}
