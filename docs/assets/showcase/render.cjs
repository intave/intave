// From the repo root, run node docs/assets/showcase/render.cjs [seconds ...]
// Needs Node, Playwright with Chromium or Chrome, and FFmpeg with libx264.
// With no timestamps this writes a silent MP4. Stills go to build/showcase.
// HEIGHT, SCALE, FPS, SHUTTER (fraction of a frame) and OUTPUT override defaults.
const fs = require('node:fs');
const path = require('node:path');
const {pathToFileURL} = require('node:url');
const {spawn} = require('node:child_process');
const {once} = require('node:events');
const bundled = path.join(process.env.USERPROFILE || process.env.HOME,
    '.cache/codex-runtimes/codex-primary-runtime/dependencies/node/node_modules');
const {chromium} =
    require(require.resolve('playwright', {paths: [__dirname, process.env.NODE_PATH || bundled]}));
const chrome =
    path.join(process.env.ProgramFiles || 'C:/Program Files', 'Google/Chrome/Application/chrome.exe');
const times = process.argv.slice(2).map(Number);
const height = Number(process.env.HEIGHT) || (times.length ? 720 : 1080);
const fps = Number(process.env.FPS) || 60;
const shutter = Number(process.env.SHUTTER ?? (times.length ? 0 : .36)) / fps;
const previews = path.resolve(__dirname, '../../../build/showcase');
const output = path.resolve(process.env.OUTPUT || path.join(__dirname, 'intave.mp4'));

async function render() {
  const browser = await chromium.launch({
    executablePath: process.env.PTR_CHROME || (fs.existsSync(chrome) ? chrome : undefined),
    headless: true,
    args: ['--enable-gpu']
  });
  let encoder;
  try {
    const page = await browser.newPage();
    const errors = [];
    page.on('pageerror', err => errors.push(err));
    page.on('console', message => {
      if (['error', 'warning'].includes(message.type())) {
        console.warn(message.text());
      }
    });
    const url = pathToFileURL(path.join(__dirname, 'index.html'));
    url.search = 'render&height=' + height + '&scale=' + (process.env.SCALE || 2);
    await page.goto(url.href);
    if (errors.length) {
      throw errors[0];
    }
    const seconds = await page.evaluate(() => duration);
    const count = Math.round(seconds * fps);
    const capture = async time => {
      const data = await page.evaluate(([t, exposure]) => {
        frame(t, exposure);
        const error = stage.gl.getError();
        if (error) {
          throw new Error('WebGL ' + error + ' at ' + t);
        }
        return canvas.toDataURL('image/png').split(',')[1];
      }, [time, shutter]);
      if (errors.length) {
        throw errors[0];
      }
      return Buffer.from(data, 'base64');
    };
    if (times.length) {
      fs.mkdirSync(previews, {recursive: true});
      for (const t of times) {
        fs.writeFileSync(path.join(previews, t + '.png'), await capture(t));
      }
      return;
    }
    encoder = spawn(process.env.FFMPEG || 'ffmpeg',
        [
          '-hide_banner', '-loglevel', 'error', '-y', '-f', 'image2pipe', '-vcodec', 'png', '-framerate',
          String(fps), '-i', 'pipe:0', '-an', '-vf',
          'scale=out_color_matrix=bt709:out_range=tv,format=yuv420p', '-c:v', 'libx264', '-preset', 'medium',
          '-crf', '15', '-colorspace', 'bt709', '-color_primaries', 'bt709', '-color_trc', 'bt709',
          '-movflags', '+faststart', output
        ],
        {stdio: ['pipe', 'ignore', 'inherit']});
    const done = once(encoder, 'close');
    for (let i = 0; i < count; i++) {
      const buffer = await capture(i / fps);
      if (!encoder.stdin.write(buffer)) {
        await once(encoder.stdin, 'drain');
      }
      if (i % fps === 0) {
        console.log(i + '/' + count);
      }
    }
    encoder.stdin.end();
    const [code] = await done;
    if (code !== 0) {
      throw Error('FFmpeg exited with ' + code);
    }
    console.log(output);
  } finally {
    if (encoder && !encoder.stdin.writableEnded) {
      encoder.stdin.destroy();
    }
    await browser.close();
  }
}
render().catch(e => {
  console.error(e);
  process.exitCode = 1;
});
