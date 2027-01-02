const canvas = document.querySelector('canvas');
const display = canvas.getContext('2d', {alpha: false});
const params = new URLSearchParams(location.search);
const height = Number(params.get('height')) || 1080;
const width = Math.round(height * 16 / 9);
canvas.width = width;
canvas.height = height;
const quality = Number(params.get('scale')) || 1;
const graphics = document.createElement('canvas');
graphics.width = Math.round(width * quality);
graphics.height = Math.round(height * quality);
const ctx = graphics.getContext('2d', {willReadFrequently: true});
ctx.setTransform(graphics.width / 1920, 0, 0, graphics.height / 1080, 0, 0);
display.imageSmoothingQuality = quality > 1 ? 'high' : 'low';
function createStage() {
  try {
    return new Stage(Math.round(width * quality), Math.round(height * quality));
  } catch (error) {
    if (params.has('render')) {
      throw error;
    }
    console.warn('Using the rendered film', error);
    return null;
  }
}
const stage = createStage();
const duration = 19.5;

// Ease into slow motion just before takeoff and back to normal after landing.
// Retime the whole scene so the camera stays on the same path as the player.
function sceneTime(seconds) {
  const extra = duration - 18;
  const start = 5.42, finish = 8.33 + extra;
  if (seconds <= start) {
    return seconds;
  }
  if (seconds >= finish) {
    return seconds - extra;
  }
  const ramp = .56;
  const slowedTime = s => {
    const u = clamp(s / ramp);
    return ramp * u * u * u * (1 - .5 * u) + max(0, s - ramp);
  };
  const elapsed = slowedTime(seconds - start) - slowedTime(seconds - finish + ramp);
  return seconds - extra * elapsed / (finish - start - ramp);
}

const radians = degrees => degrees * PI / 180;
const during = (t, start, inEnd, outStart, end) => ease(start, inEnd, t) * (1 - ease(outStart, end, t));
const shift = (p, x, y, z) => [p[0] + x, p[1] + y, p[2] + z];
const horizontal = a => [cos(a), 0, sin(a)];
const side = a => [-sin(a), 0, cos(a)];
const heading = a => [horizontal(a), Y, side(a)];
const transform = (p, basis, v) =>
    add(add(add(p, mul(basis[0], v[0])), mul(basis[1], v[1])), mul(basis[2], v[2]));
const rotate =
    ([f, u, s], a) => [add(mul(f, cos(a)), mul(u, sin(a))), add(mul(u, cos(a)), mul(f, -sin(a))), s];

// Selected displacements accumulated from the simple_walking PTR, ticks 21–32.
// Rotate the shot by 180 degrees so the jump moves left to right.
const takeoff = [1.32, 0, -.16];
const flight = [
  [0,0,0],
  [.5059313,.42,.0363326],
  [.8075253,.7532,.0586872],
  [1.1073124,1.001336,.081729],
  [1.4054553,1.1661093,.1053962],
  [1.702102,1.2491871,.1296325],
  [1.9973871,1.2491871,.1543868],
  [2.2914332,1.1707871,.1796123],
  [2.5843518,1.0155551,.2052668],
  [2.8762443,.7850277,.2313115],
  [3.1672032,.4807109,.2577113],
  [3.4573124,.1040804,.2844344],
  [3.7466484,0,.3114516]
].map(p=>add(p,takeoff));
const landing = flight.at(-1);
const stand = shift(landing, .87, 0, 0);
function flightTick(t) {
  const u = clamp((t - 6.02) / 1.82);
  // Hold a little longer at the apex. The player and overlay share one clock.
  return 12 * (u + .032 * sin(2 * PI * u) - .56 * u * pow(1 - u, 29));
}

// Align each contact to the closest frame in the 60 fps cut. Each entry
// is the continuous tick value at which the actor reaches that waypoint.
const contactTicks = flight.map((_, index) => {
  const fps = 60;
  let low = 0, high = Math.round(duration * fps);
  while (low < high) {
    const frame = Math.floor((low + high) / 2);
    if (flightTick(sceneTime((frame + .5) / fps)) < index) {
      low = frame + 1;
    } else {
      high = frame;
    }
  }
  return flightTick(sceneTime(low / fps));
});

function playerTick(clock) {
  const end = contactTicks.findIndex(value => value >= clock);
  if (end < 0) {
    return flight.length - 1;
  }
  if (contactTicks[end] === clock) {
    return end;
  }
  // Blend the two sub-frame offsets, easing slightly through each contact.
  const a = contactTicks[end - 1], b = contactTicks[end];
  const aligned = clock + mix(end - 1 - a, end - b, ease(a, b, clock));
  return aligned - .034 * sin(2 * PI * aligned);
}

function heroPosition(t, tick = playerTick(flightTick(t))) {
  if (t < 6.02) {
    return blend([-1, 0, -.16], takeoff, ease(2.7, 4.14, t));
  }
  if (t < 7.84) {
    return interpolatePath(flight, tick);
  }
  return blend(landing, stand, 1 - pow(1 - clamp((t - 7.84) / .81), 2));
}

function targetPosition(t) {
  const jump = clamp((t - 10.43) / .86);
  const strafe = 1.03 * ease(12.65, 13.58, t) - 2.38 * ease(13.58, 14.68, t) + 1.08 * ease(14.68, 15.28, t);
  return shift(stand, 2.15 + 2.04 * (1 - pow(1 - jump, 2)), 1.51 * jump * (1 - jump), strafe);
}

function randomSequence(seed) {
  return () => {
    seed = (Math.imul(seed, 1664525) + 1013904223) >>> 0;
    return seed / 4294967296;
  };
}

// Time, point of interest, distance, azimuth, elevation, vertical FOV, aperture.
// Interpolate in polar coordinates to keep a continuous arc through the dolly.
const shot = [
  [ 0.00,-1.00,.50,-.16,10.66,   0,89.99,33,.002],
  [  .92,-1.00,.54,-.16,10.08,   2,87.9, 33,.003],
  [ 1.65,-1.08,.72,-.16, 8.67,  18,61.0, 32,.007],
  [ 2.67,-1.00,.98,-.16, 4.93,  47,19.5, 29,.020],
  [ 3.03,-.57,.96,-.16, 4.99,  39,14.4, 29,.018],
  [ 3.68, 1.57,.88,-.11, 6.46,  10,13.4, 32,.013],
  [ 4.47, 2.86,.94,-.02, 7.30, -23,21.5, 32,.012],
  [ 5.57, 3.05,1.18,.03, 7.78, -39,29.3, 32,.01],
  [ 6.12, 3.08,1.46,.04, 7.71, -36,25.9, 31,.011],
  [ 6.97, 3.33,1.69,.04, 7.52, -10, 9.0, 31.6,.012],
  [ 7.64, 4.56,1.19,.10, 5.94,  11, 8.0, 32,.02],
  [ 8.08, 5.64,.86, .14, 5.38,  17,11.1, 32,.017],
  [ 9.12, 6.96,.98, .15, 5.70,  19,18.3, 32,.008],
  [10.26, 7.08,.99, .15, 5.55,  11,16.3, 31,.007],
  [11.11, 8.00,1.10,.15, 7.17,   5,13.4, 32,.008],
  [11.79, 8.03,1.04,.15, 7.18,  -4,11.4, 32,.008],
  [12.10, 8.08,1.04,.15, 7.01, -13,11.7, 32,.008],
  [12.81, 9.23,1.21,.23, 5.38, -57, 8.3, 40,.023],
  [13.32,10.06,1.19,.25, 3.89, -83, 6.9, 43,.026],
  [14.55,10.09,1.13,.14, 3.69, -91, 5.4, 43,.026],
  [15.17,10.09,1.15,.19, 3.55, -93, 5.5, 43,.027],
  [16.03,10.07,1.12,.91, 3.62, -97, 6.8, 43,.027],
  [18.00,10.04,1.08,.86, 3.60,-104, 7.2, 43,.027]
];

function spline(keys, t) {
  let i = 0;
  while (i < keys.length - 2 && t > keys[i + 1][0]) {
    i++;
  }
  const a = keys[i], b = keys[i + 1];
  const dt = b[0] - a[0], u = clamp((t - a[0]) / dt);
  const tangent = (k, j) => {
    if (k === 0 || k === keys.length - 1) {
      return 0;
    }
    const v = (keys[k][j] - keys[k - 1][j]) / (keys[k][0] - keys[k - 1][0]);
    const w = (keys[k + 1][j] - keys[k][j]) / (keys[k + 1][0] - keys[k][0]);
    return v * w <= 0 ? 0 : 2 * v * w / (v + w);
  };
  return a.slice(1).map((v, index) => {
    const j = index + 1;
    return mix(v, b[j], ease(0, 1, u)) + dt * u * (1 - u) * ((1 - u) * tangent(i, j) - u * tangent(i + 1, j));
  });
}

function cameraAt(t) {
  const [x, y, z, distance, bearing, tilt, fov, aperture] = spline(shot, t);
  const az = radians(bearing), el = radians(tilt);
  const axis = [sin(az) * cos(el), sin(el), cos(az) * cos(el)];
  const at = [x, y, z];
  const eye = add(at, mul(axis, distance));
  const hero = heroPosition(t, flightTick(t)), target = targetPosition(t);
  const combat = ease(7.85, 9.43, t);
  const shoulder = ease(12.12, 13.49, t);
  const aim = shift(target, 0, 1.29, 0);
  const center = blend(shift(hero, 0, 1.15, 0), aim, .5 * combat + .5 * shoulder);
  const focus = blend(center, at, during(t, 3.83, 4.59, 6.12, 7.23) * .68);
  const focalDistance = mix(dot(subtract(eye, center), axis), distance, .72 * during(t, 3.63, 4.7, 6, 6.75));
  const swing = during(t, 10.37, 10.444, 10.463, 10.79);
  const miss = during(t, 11.37, 11.54, 11.64, 12.07);
  const marker = during(t, 5.51, 5.92, 7.77, 8.31);
  const fill = ease(12.32, 13.13, t);
  let light = shift(landing, 0, .24, 0);
  let emission = [1, .52, .16];
  if (fill > 0) {
    light = shift(target, -1.23, 2.03, .31);
    emission = [.95, .78, .72];
  } else if (miss > 0) {
    light = shift(hero, 2.95, 1.3, 0);
    emission = [1, .07, .048];
  } else if (swing > 0) {
    light = shift(target, -.40, 1.23, .07);
  }
  return {
    at,
    eye,
    focus,
    fov,
    aperture,
    focalDistance,
    flash: light,
    emission,
    strength: 2.9 * swing + .46 * miss + .21 * marker + .31 * fill,
    brightness: ease(.06, .68, t) * (1 - .24 * during(t, 3.95, 4.81, 5.48, 6.23))
  };
}

function scene(t, exposureIndex, phase) {
  landscape(t);
  const hero = heroPosition(t), target = targetPosition(t);
  const eye = t < 14 ? courier(t, hero, target) : null;
  if (t > 8.02) {
    rival(t, target, hero);
  }
  if (t > 10.413 && t < 11.1) {
    impactFragments(t - 10.413);
  }
  const camera = cameraAt(t);
  stage.render(camera, exposureIndex, phase);
  return {hero, target, eye};
}

function frame(seconds, exposure = 0) {
  const t = sceneTime(seconds);
  // Integrate motion only in the set. Measure and draw at the center of the
  // exposure so the diagnostic lines, points and brackets stay sharp.
  let samples = 0;
  if (exposure > 0) {
    const fast = (t > 10.16 && t < 10.42) || (t > 11.26 && t < 11.49);
    const sweep = (t > 1.18 && t < 1.78) || (t > 8.38 && t < 8.93) || (t > 12.11 && t < 13.2);
    samples = fast ? 13 : sweep ? 5 : 2;
  }
  for (let i = 0; i < samples; i++) {
    const dt = (i + 1) * exposure / (2 * samples + 1);
    scene(sceneTime(seconds - dt), i * 2, -i - 1);
    scene(sceneTime(seconds + dt), i * 2 + 1, i + 1);
  }
  const actors = scene(t, 2 * samples, 0);
  display.drawImage(stage.canvas, 0, 0, width, height);
  const falloff = ease(17.16, 17.78, t);
  if (falloff > 0) {
    display.fillStyle = 'rgba(0,0,0,' + falloff + ')';
    display.fillRect(0, 0, width, height);
  }
  if (t > 3.1) {
    ctx.clearRect(0, 0, 1920, 1080);
    diagnostics(t, actors);
    display.drawImage(graphics, 0, 0, width, height);
  }
  const fade = ease(17.39, 17.94, t);
  if (fade > 0) {
    display.fillStyle = 'rgba(0,0,0,' + fade + ')';
    display.fillRect(0, 0, width, height);
  }
}

// The same transport works with the local movie if WebGL 2 is unavailable.
const movie = stage ? null : document.createElement('video');
const surface = movie || canvas;
if (movie) {
  movie.muted = true;
  movie.loop = true;
  movie.playsInline = true;
  movie.src = 'intave.mp4';
  movie.setAttribute('aria-label', canvas.getAttribute('aria-label'));
  canvas.replaceWith(movie);
}
let playhead = 0, start = 0, animationId;
let playing = false, drag = null;

function setPlaying(next) {
  if (playing === next) {
    return;
  }
  playing = next;
  if (movie) {
    if (playing) {
      movie.play().catch(() => {
        playing = false;
      });
    } else {
      movie.pause();
      playhead = movie.currentTime;
    }
  } else if (playing) {
    start = performance.now() - playhead * 1000;
    animationId = requestAnimationFrame(tick);
  } else {
    cancelAnimationFrame(animationId);
  }
}

function seek(t) {
  playhead = max(0, min(duration, t));
  start = performance.now() - playhead * 1000;
  if (movie) {
    movie.currentTime = playhead;
  } else {
    frame(playhead);
  }
}

function tick(now) {
  playhead = max(0, (now - start) * .001) % duration;
  frame(playhead);
  animationId = requestAnimationFrame(tick);
}

surface.addEventListener('pointerdown', e => {
  if (!e.isPrimary || e.button !== 0) {
    return;
  }
  surface.setPointerCapture(e.pointerId);
  drag = {x: e.clientX, playing, moved: false};
  setPlaying(false);
});
surface.addEventListener('pointermove', e => {
  if (!drag || !e.isPrimary) {
    return;
  }
  if (abs(e.clientX - drag.x) > 3) {
    drag.moved = true;
  }
  if (drag.moved) {
    const rect = surface.getBoundingClientRect();
    seek(duration * (e.clientX - rect.x) / rect.width);
  }
});
surface.addEventListener('pointerup', e => {
  if (!drag || !e.isPrimary) {
    return;
  }
  setPlaying(drag.moved ? drag.playing : !drag.playing);
  drag = null;
});
surface.addEventListener('pointercancel', e => {
  if (!drag || !e.isPrimary) {
    return;
  }
  setPlaying(drag.playing);
  drag = null;
});
addEventListener('keydown', e => {
  if (drag || e.ctrlKey || e.altKey || e.metaKey) {
    return;
  }
  if (e.code === 'Space') {
    e.preventDefault();
    if (!e.repeat) {
      setPlaying(!playing);
    }
  }
  if (e.key === 'ArrowRight' || e.key === 'ArrowLeft') {
    e.preventDefault();
    setPlaying(false);
    const step = e.key === 'ArrowRight' ? 1 : -1;
    seek(e.shiftKey ? playhead + step : (Math.round(playhead * 60) + step) / 60);
  }
  if (e.key === 'Home') {
    seek(0);
  }
});
if (!params.has('render')) {
  addEventListener('DOMContentLoaded', () => {
    if (stage) {
      frame(0);
    }
    setPlaying(true);
  }, {once: true});
}
