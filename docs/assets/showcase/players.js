const subtract = (a, b) => add(a, mul(b, -1));
const roll = ([f, u, s], a) => [f, add(mul(u, cos(a)), mul(s, sin(a))), add(mul(s, cos(a)), mul(u, -sin(a)))];

// The slim model in PtrBranchingVisualizationTest is 32 texture pixels tall.
// All dimensions are local depth, height, width. Local +X is the player's gaze.
const px = 1.8 / 32;
const atPixel = (p, frame, x, y, z) => transform(p, frame, mul([x, y, z], px));

function part(layers, frame, center) {
  for (const [i, tile] of layers.entries()) {
    const size = tile.pixels.map(n => (n + i * .5) * px);
    stage.box(center, size, tile, frame);
  }
}

// Rigid, single-piece legs rotate at the hips. Account for the lowest boot
// corner during contact, then let the legs clear the ground during the jump.
function pose(root, yaw, lean, rollAngle, look, pitch, legs, arms, crouch, air) {
  const lower = heading(yaw);
  const reach = legs.map(a => 12 * cos(a) + 2 * abs(sin(a)) + .065);
  const lift = mix(max(10.98, ...reach), 12, air);
  const hips = shift(root, 0, lift * px, 0);
  const waist = atPixel(hips, lower, -crouch * .76, -crouch, 0);
  const upper = roll(rotate(lower, lean), rollAngle);
  const facing = roll(rotate(heading(look), pitch), rollAngle * .47);
  const neck = atPixel(waist, upper, 0, 12, 0);
  const head = atPixel(neck, facing, 0, 4, 0);
  return {root, lower, hips, waist, upper, head, facing, legs, arms};
}

function drawPlayer(skin, actor, emit = part) {
  const {lower, hips, waist, upper, head, facing, legs, arms} = actor;
  emit(skin.head, facing, head);
  emit(skin.body, upper, atPixel(waist, upper, 0, 6, 0));
  let hand;
  for (const [i, sign] of [-1, 1].entries()) {
    const leg = roll(rotate(lower, legs[i]), -.029 * sign);
    const hip = atPixel(hips, lower, 0, 0, sign * 2.045);
    emit(sign > 0 ? skin.rightLeg : skin.leftLeg, leg, atPixel(hip, leg, 0, -6, 0));
    const [pitch, spread] = arms[i];
    const axis = roll(rotate(upper, pitch), -spread * sign);
    const shoulder = atPixel(waist, upper, 0, 10, 5 * sign);
    emit(sign > 0 ? skin.rightArm : skin.leftArm, axis, atPixel(shoulder, axis, 0, -4, sign * .5));
    if (sign > 0) {
      hand = atPixel(shoulder, axis, .25, -8.7, .5);
    }
  }
  return hand;
}

// An original, stepped iron blade. The blade is drawn on the diagonal of
// the item grid so the individual square pixels stay visible during a swing.
function bladePixels() {
  const result = [];
  const outline = 0x202431;
  for (let i = -4; i <= 13; i++) {
    for (let j = -4; j <= 13; j++) {
      const along = i + j, edge = i - j;
      const d = abs(edge);
      let color;
      if (along >= 9 && d <= 2) {
        color = d === 2 ? outline : edge > 0 ? 0xe2f8ff : edge < 0 ? 0x719aba : 0xacc7d7;
        if (i === 13 || j === 13) {
          color = outline;
        }
      } else if (along >= 4 && along <= 8 && d <= 6) {
        color = d === 6 || along === 4 || along === 8 ? outline :
            d < 2                                     ? 0x9f2723 :
            d === 2                                   ? 0xffdb79 :
                                                        0xb98442;
      } else if (along >= -4 && along < 4 && d < 2) {
        color = d ? 0x492f2b : 0x9a5941;
      } else if (along >= -7 && along <= -5 && d < 3) {
        color = d === 2 || along === -7 ? outline : 0xe9aa4a;
      } else {
        continue;
      }
      result.push({i, j, color});
    }
  }
  return result;
}
const itemPixels = bladePixels();

function sword(grip, azimuth, pitch, drawn) {
  if (drawn <= .002) {
    return null;
  }
  const frame = rotate(heading(azimuth), pitch - PI * .25);
  const size = .0644 * drawn;
  for (const {i, j, color} of itemPixels) {
    const c = transform(grip, frame, [i * size, j * size, 0]);
    stage.box(c, [size, size, size], tiles.solid, frame, color);
  }
  return transform(grip, frame, [13.5 * size, 13.5 * size, 0]);
}

function impactFragments(age) {
  const random = randomSequence(35);
  const contact = shift(stand, 1.85, 1.21, .06);
  for (let i = 0; i < 11; i++) {
    const lifetime = .25 + random() * .38;
    const size = .017 + random() * .036;
    const v = [random() * 3.32 - 1.42, random() * 4 - 1.1, random() * 3 - 1.23];
    if (age >= lifetime) {
      continue;
    }
    const p = shift(add(contact, mul(v, age)), 0, -5.7 * age * age, 0);
    const extent = size * (1 - ease(lifetime * .36, lifetime, age));
    const axis = rotate(heading(i * 1.78 + age * 7), i * .71 - age * 11);
    stage.box(p, mul([.82, 1, .65], extent), tiles.ember, axis, i % 3 === 0 ? 0xff8122 : 0xffc859);
  }
}

const strikes=[
  // time, shoulder rotation, windup, blade pitch, torso, sweep
  [8.14,-.12,.14,-43,.14,0],
  [8.46,-.57,.14,-39,.21,0],
  [8.99,-.10,.66, 26,.13,0],
  [9.49,-.13,.72, 27,.16,0],
  [9.97,-.39,1.21, 86,.42,-.04],
  [10.14,.16,1.38,112,.46,-.033],
  [10.28,1.01,.92,77,.18,.04],
  [10.405,1.47,.231, 5,-.53,.176],
  [10.459,1.51,.19, 0,-.56,.19],
  [10.645,1.13,.13,-22,-.68,.22],
  [10.88,-.09,.49, 16,.02,0],
  [11.11,-.28,1.06,72,.4,-.035],
  [11.24,.23,1.31,108,.41,-.04],
  [11.34,1.03,.86,68,.08,.04],
  [11.48,1.45,.20, 7,-.51,.19],
  [11.63,1.31,.10,-20,-.66,.19],
  [12.13,-.17,.54, 18,.07,0],
  [12.55,-.16,.65, 36,.12,0],
  [13.23,-.27,.14,-43,.05,0]
];

function courierPose(t, root, target) {
  const run = during(t, 2.52, 3.16, 7.99, 8.52);
  const poised = during(t, 3.64, 4.19, 7.83, 8.12);
  const load = during(t, 5.46, 5.84, 5.88, 6.13);
  const flight = during(t, 5.91, 6.60, 6.96, 7.84);
  const land = during(t, 7.68, 7.89, 7.91, 8.31);
  const attack = during(t, 10.15, 10.43, 10.55, 10.95) + during(t, 11.24, 11.48, 11.61, 12.13);
  const guard = ease(8.13, 8.68, t);
  const [swing, windup, bladePitch, twist, dip] = spline(strikes, t);
  const lookAt = Math.atan2(target[2] - root[2], target[0] - root[0]);
  const look = .88 * (1 - ease(2.13, 3.03, t)) + .077 * run + lookAt * ease(8.5, 9.14, t) +
      .16 * during(t, 8.39, 8.86, 8.91, 9.63);
  const pitch = .115 * during(t, 1.33, 2.21, 2.58, 3.06) + .151 * during(t, 4.87, 5.98, 6.37, 6.98) -
      .23 * during(t, 6.38, 7.31, 7.86, 8.45) - .066 * ease(9, 9.4, t);
  const stride = sin((root[0] + 1) * PI / .861 + .28) * .785 * run;
  const gait = mix(stride, .365 + .528 * flight + .14 * land, poised);
  const stance = .121 * (1 - run) + .065 * guard + .062 * attack;
  const twistBase = .72 * (1 - ease(2.21, 3.28, t)) + .076 * run;
  const yaw = mix(twistBase, twist, guard);
  const lean = -.073 * run - .204 * land - .237 * load - .122 * attack - .014 * sin(2.37 * t);
  const crouch = .94 * during(t, 2.36, 2.74, 2.74, 3.04) + 1.64 * load + 1.53 * land + .71 * attack;
  const legs = [-gait - .14 * flight - stance, gait - .061 * flight + stance];
  const arms = [-1, 1].map(sign => {
    const idlePitch = .046 * sin(t * 1.34) * sign;
    const spread = .058 + .043 * cos(t * 1.8) + .065 * run;
    const angle = idlePitch - gait * sign * (.85 + .22 * land) + .071 * run - .139 * load;
    if (sign > 0) {
      return [mix(angle, swing + .45 * windup, guard), spread + .082 * guard];
    }
    return [angle - .43 * attack + .059 * guard, spread];
  });
  const actor = pose(root, yaw, lean, 0, look, pitch, legs, arms, crouch, flight);
  return {...actor, bladePitch: radians(bladePitch), bladeYaw: twist * .42 + dip};
}

function courier(t, root, target) {
  stage.leadFoot = root;
  const actor = courierPose(t, root, target);
  const hand = drawPlayer(tiles.lead, actor);
  sword(hand, actor.bladeYaw, actor.bladePitch, ease(8.43, 8.66, t));
  return atPixel(actor.head, actor.facing, 4.17, -.55, 1.5);
}

function rivalPose(t, target, hero) {
  const approach = 1 - ease(8.02, 9.28, t);
  const root = shift(target, 3.46 * approach, 0, -.42 * approach);
  const aim = Math.atan2(root[2] - hero[2], root[0] - hero[0]);
  const turn = ease(12.37, 12.65, t);
  const slide = during(t, 12.37, 12.92, 15.07, 15.58);
  const recoil = during(t, 10.43, 10.66, 10.82, 11.30);
  const stagger = during(t, 11.17, 11.34, 11.34, 11.71);
  const walking = during(t, 8.04, 8.27, 8.91, 9.28);
  const drift = (targetPosition(t + .041)[2] - targetPosition(t - .041)[2]) / .22;
  const bank = (targetPosition(t + .161)[2] - target[2]) * slide;
  const yaw = PI - .26 - .18 * approach + .17 * turn - .54 * drift + .31 * aim * slide;
  const pace = sin(-3.46 * approach * PI / .92) * walking * .75;
  const lateral = sin((t - 12.65) * 10.83) * min(1, abs(drift) * 1.3) * .65;
  const gait = pace + .54 * recoil + lateral;
  const stance = .165 * (1 - walking) * (1 - recoil) * (1 - slide);
  const legs = [-gait + stance, gait - stance];
  const lean = .216 * recoil - .121 * walking - .095 * slide - .014 * sin(t * 2.9);
  const look = PI + aim - .36 * during(t, 8, 8.7, 11.94, 13.2);
  const pitch = .212 * recoil - .019 + .041 * slide;
  const crouch = 1.28 * stagger + .66 * slide + 1.15 * during(t, 15.17, 15.31, 15.31, 15.59);
  const brace = during(t, 9.34, 10.24, 10.36, 10.71) + .65 * during(t, 11.06, 11.33, 11.72, 12.33);
  const arms = [-1, 1].map(sign => {
    const idle = .043 * sin(t * 1.42 + .4) * sign;
    const angle = idle - .81 * gait * sign + .46 * recoil + .34 * brace + .115 * slide;
    return [angle, .073 + .047 * cos(t * 1.8) + .145 * recoil + .077 * slide];
  });
  return pose(root, yaw, lean, -.17 * bank, look, pitch, legs, arms, crouch, recoil);
}

function rival(t, target, hero) {
  const actor = rivalPose(t, target, hero);
  stage.rivalFoot = actor.root;
  drawPlayer(tiles.rival, actor);
}

function faceCenter(t) {
  const {head, facing} = rivalPose(t, targetPosition(t), stand);
  return atPixel(head, facing, 4.06, -.6, 0);
}
