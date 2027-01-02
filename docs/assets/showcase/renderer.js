// Instanced pixel-textured cuboids in block space, with Y pointing up.
const {sin, cos, sqrt, abs, min, max, pow, PI} = Math;
const add = (a, b) => [a[0] + b[0], a[1] + b[1], a[2] + b[2]];
const mul = (a, s) => [a[0] * s, a[1] * s, a[2] * s];
const dot = (a, b) => a[0] * b[0] + a[1] * b[1] + a[2] * b[2];
const cross = (a, b) => [a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0]];
const unit = a => mul(a, 1 / Math.hypot(...a));
const clamp = x => min(1, max(0, x));
const mix = (a, b, t) => a + (b - a) * t;
const blend = (a, b, t) => a.map((v, i) => mix(v, b[i], t));
function ease(a, b, x) {
  const u = clamp((x - a) / (b - a));
  return u * u * (3 - 2 * u);
}
const rgb = n => [(n >> 16) / 255, ((n >> 8) & 255) / 255, (n & 255) / 255];
const X = [1, 0, 0], Y = [0, 1, 0], Z = [0, 0, 1], zero = [0, 0, 0];

// Axis-aligned faces have their own texel grids. The color and shadow passes
// both use the same cutouts, including the second layer of a player skin.
const boxVertex = `#version 300 es
layout(location=0) in vec3 corner;
layout(location=1) in vec3 normal;
layout(location=2) in vec4 center;
layout(location=3) in vec4 halfSize;
layout(location=4) in vec3 tint;
layout(location=5) in vec3 axisX;
layout(location=6) in vec3 axisY;
layout(location=7) in vec3 axisZ;
layout(location=8) in vec3 pixels;
uniform vec3 eye, lightCenter;
uniform mat3 view, light;
uniform vec2 lens, jitter;
uniform bool shadow;
out vec3 p, n;
out vec2 uv;
flat out vec3 tile, surface;
flat out float material;
void main() {
  mat3 basis=mat3(axisX,axisY,axisZ);
  p=center.xyz+basis*(corner*halfSize.xyz);
  n=basis*normal;
  surface=tint;
  material=halfSize.w;
  vec3 q=corner*.5+.5;
  if (normal.x!=0.) {
    uv=vec2(normal.x>0.?1.-q.z:q.z,1.-q.y);
    tile=vec3(pixels.zy,center.w+(normal.x>0.?0.:1.));
  } else if (normal.z!=0.) {
    uv=vec2(normal.z>0.?q.x:1.-q.x,1.-q.y);
    tile=vec3(pixels.xy,center.w+(normal.z>0.?2.:3.));
  } else {
    uv=vec2(1.-q.z,normal.y>0.?q.x:1.-q.x);
    tile=vec3(pixels.zx,center.w+(normal.y>0.?4.:5.));
  }
  vec3 v=view*(p-eye);
  gl_Position=shadow ? vec4(light*(p-lightCenter)/vec3(9.,9.,14.),1.)
                     : vec4(v.xy*lens+jitter*v.z,1.003*v.z-.12018,v.z);
}`;

const readTile = `
precision highp float;
precision highp sampler2DArray;
uniform sampler2DArray pixelsMap;
in vec2 uv;
flat in vec3 tile;
vec3 texel() {
  vec2 cell=clamp(floor(uv*tile.xy),vec2(0.),tile.xy-1.);
  vec4 pixel=texelFetch(pixelsMap,ivec3(cell,tile.z),0);
  if(pixel.a<.5){discard;}
  return pixel.rgb;
}`;
const shadowFragment = `#version 300 es
${readTile}
void main() {
  texel();
}`;

const boxFragment = `#version 300 es
${readTile}
in vec3 p,n;
flat in vec3 surface;
flat in float material;
uniform mat3 view,light;
uniform vec3 lightCenter,sun,focus,flash,emission,leadFoot,rivalFoot;
uniform highp sampler2D shadowMap;
uniform float strength;
layout(location=0) out vec4 color;
layout(location=1) out vec4 normal;
const mat2 spin=mat2(-.73737,.67549,-.67549,-.73737);
float visibility(vec3 world,vec3 N) {
  vec3 sc=light*(world+N*.006-lightCenter);
  vec2 slope=(light*N).xy;
  float dz=max(.16,dot(N,sun));
  float bias=.0025;
  float seed=fract(52.982*fract(dot(gl_FragCoord.xy,vec2(.06711056,.00583715))));
  vec2 dir=vec2(cos(seed*6.283),sin(seed*6.283));
  float count=0.,blocker=0.;
  // Width of the penumbra depends on the distance to the blocker.
  for(int i=0;i<13;++i) {
    dir=spin*dir;
    vec2 shift=dir*(float(i)+seed)*.010;
    float h=(texture(shadowMap,(sc.xy+shift)/18.+.5).r-.5)*28.;
    float delta=sc.z+dot(shift,slope)/dz-h;
    if(delta>.013){
      count+=1.;
      blocker+=clamp(delta,0.,1.95);
    }
  }
  float penumbra=.007+.061*blocker/max(1.,count);
  float lit=0.;
  for(int i=0;i<28;++i) {
    dir=spin*dir;
    vec2 shift=dir*sqrt((float(i)+seed)/28.)*penumbra;
    float z=(texture(shadowMap,(sc.xy+shift)/18.+.5).r-.5)*28.;
    float delta=sc.z+dot(shift,slope)/dz-z;
    lit+=smoothstep(-.004,.003,bias-delta);
  }
  return lit/28.;
}
float footShadow(vec3 at,vec3 feet){
  vec3 d=feet-at;
  float ground=step(-.002,d.y)*(1.-smoothstep(0.,1.95,d.y));
  float radius=dot(d.xz,d.xz);
  return ground*(1.-smoothstep(.018,.28,radius));
}
void main() {
  vec3 N=normalize(n);
  vec3 albedo=surface*texel();
  vec3 pigment=pow(max(vec3(.0),albedo),vec3(2.2));
  float incidence=max(dot(N,sun),0.);
  float lit=incidence>.001 ? visibility(p,N) : 0.;
  float sky=.5+N.y*.5;
  float fill=max(0.,dot(N,normalize(vec3(-.25,.78,.96))));
  float back=max(0.,dot(N,normalize(vec3(-.85,.35,-.73))));
  vec3 hemi=mix(vec3(.22,.216,.224),vec3(.44,.49,.59),sky);
  vec3 diffuse=hemi+vec3(.33,.344,.39)*fill+back*vec3(.15,.23,.356);
  diffuse+=vec3(1.,.905,.766)*incidence*lit*1.52;
  bool ground=material==1.;
  bool foliage=material==2.;
  bool avatar=material==3.;
  bool ember=material==4.;
  if (foliage){
    diffuse+=vec3(.19,.168,.117)+vec3(1.,.78,.53)*max(0.,-dot(N,sun))*.52;
  }
  if (avatar){
    diffuse+=vec3(.208,.214,.245);
  }
  if(ground){
    diffuse=mix(diffuse,vec3(.86,.91,.94),.23);
    float contact=footShadow(p,leadFoot)+footShadow(p,rivalFoot);
    diffuse*=1.-.49*contact*max(0.,N.y);
  }
  vec3 result=pigment*diffuse;
  if(ember){result=pigment*2.7;}
  if(ground||foliage){result*=.71;}
  vec3 incident=flash-p;
  result+=emission*strength*(.12+max(.0,dot(normalize(incident),N)))/(1.+11.*dot(incident,incident));
  float dist=length((p-focus)*vec3(.84,.72,1.12));
  float stage=exp(-pow(dist/4.27,3.2));
  result*=mix(.006,.89,stage);
  result*=smoothstep(-2.31,-.42,p.y)*.994+.006;
  color=vec4(sqrt(clamp(result*.25,.0,1.)),1.);
  normal=vec4(.5+.5*view*N,1.);
}`;
const screenVertex = `#version 300 es
out vec2 uv;
void main(){
  uv=vec2(gl_VertexID==1?2.:0.,gl_VertexID==2?2.:0.);
  gl_Position=vec4(uv*2.-1.,0.,1.);
}`;

const screenFragment = `#version 300 es
precision highp float;
precision highp sampler2D;
uniform sampler2D imageMap,depthMap,normalMap;
uniform float focalDistance,aperture,brightness,weight;
uniform vec2 lens;
in vec2 uv;
out vec4 outColor;
float depth(vec2 coord) {
  return .12018/(1.003-(texture(depthMap,coord).r*2.-1.));
}
vec3 position(vec2 coord) {
  return vec3((coord*2.-1.)/lens,1.)*depth(coord);
}
const mat2 spin=mat2(-.73737,.67549,-.67549,-.73737);
void main(){
  vec3 pos=position(uv);
  vec3 c=texture(imageMap,uv).rgb;
  vec2 coord=uv-.5;
  float seed=fract(52.982*fract(dot(gl_FragCoord.xy,vec2(.06711056,.00583715))));
  vec2 dir=vec2(cos(seed*6.283),sin(seed*6.283));
  if(pos.z<39.) {
    vec3 N=normalize(texture(normalMap,uv).rgb*2.-1.);
    float obscured=0.;
    vec2 amplitude=lens*.34/pos.z;
    for(int i=0;i<24;i++) {
      float r=(float(i)+.45+seed*.5)/24.;
      dir=spin*dir;
      vec3 diff=position(uv+dir*amplitude*r*r)-pos;
      float d=length(diff);
      obscured+=max(0.,(dot(N,diff)-.003)/(d+.003)-.075)*(1.-smoothstep(.06,.52,d));
    }
    c*=exp(-obscured*.161);
  }
  float radius=clamp((abs(pos.z-focalDistance)-.21)*aperture/max(.5,pos.z),0.,.019);
  if(radius>.0005) {
    vec3 blurred=vec3(0.);
    float weights=0.;
    for(int i=0;i<36;i++) {
      dir=spin*dir;
      vec2 s=uv+dir*vec2(.5625,1.)*radius*sqrt((float(i)+.33)/36.);
      float weight=smoothstep(-1.,-.12,depth(s)-pos.z);
      blurred+=texture(imageMap,s).rgb*weight;
      weights+=weight;
    }
    c=mix(c,blurred/max(weights,1.),smoothstep(.0005,.0029,radius)*.9);
  }
  c=4.*c*c*(1.-1.03*dot(coord,coord));
  c=max(vec3(.0),c-.002);
  c=(c*(2.18*c+.165))/(c*(2.14*c+.63)+.25);
  c=pow(clamp(c,.0,1.),vec3(.475));
  c+=vec3((seed-.5)*.015*smoothstep(.01,.14,c.g));
  outColor=vec4(c*brightness,weight);
}`;

function cubeMesh() {
  const vertices = [];
  const uv = [[-1, -1], [1, -1], [1, 1], [-1, -1], [1, 1], [-1, 1]];
  for (let axis = 0; axis < 3; axis++) {
    for (const sign of [-1, 1]) {
      const normal = [0, 0, 0];
      normal[axis] = sign;
      for (const [a, b] of uv) {
        const p = normal.slice();
        p[(axis + 1) % 3] = a;
        p[(axis + 2) % 3] = b * sign;
        vertices.push(...p, ...normal);
      }
    }
  }
  return new Float32Array(vertices);
}

const identity = [X, Y, Z], white = [1, 1, 1];
const stride = 23;

class Stage {
  constructor(width, height) {
    this.canvas = document.createElement('canvas');
    this.canvas.width = width;
    this.canvas.height = height;
    const gl = this.gl = this.canvas.getContext('webgl2', {alpha: false, antialias: false});
    if (!gl) {
      throw new Error('WebGL 2 is required');
    }
    function program(vs, fs) {
      const handle = gl.createProgram();
      for (const [type, src] of [[gl.VERTEX_SHADER, vs], [gl.FRAGMENT_SHADER, fs]]) {
        const shader = gl.createShader(type);
        gl.shaderSource(shader, src);
        gl.compileShader(shader);
        if (!gl.getShaderParameter(shader, gl.COMPILE_STATUS)) {
          throw Error(gl.getShaderInfoLog(shader));
        }
        gl.attachShader(handle, shader);
      }
      gl.linkProgram(handle);
      if (!gl.getProgramParameter(handle, gl.LINK_STATUS)) {
        throw Error(gl.getProgramInfoLog(handle));
      }
      const locations = {};
      return {
        use() {
          gl.useProgram(handle);
        },
        set(name, value) {
          const loc = locations[name] ??= gl.getUniformLocation(handle, name);
          if (!loc) {
            return;
          }
          if (value.length === 9) {
            gl.uniformMatrix3fv(loc, false, value);
          } else if (value.length === 3) {
            gl.uniform3fv(loc, value);
          } else if (value.length === 2) {
            gl.uniform2fv(loc, value);
          } else if (typeof value === 'boolean' || name.endsWith('Map')) {
            gl.uniform1i(loc, value);
          } else {
            gl.uniform1f(loc, value);
          }
        }
      };
    }
    this.solid = program(boxVertex, boxFragment);
    this.shadow = program(boxVertex, shadowFragment);
    this.post = program(screenVertex, screenFragment);
    this.atlas = buildAtlas(gl);
    const mesh = cubeMesh();
    this.vertices = mesh.length / 6;
    this.vao = gl.createVertexArray();
    gl.bindVertexArray(this.vao);
    gl.bindBuffer(gl.ARRAY_BUFFER, gl.createBuffer());
    gl.bufferData(gl.ARRAY_BUFFER, mesh, gl.STATIC_DRAW);
    for (let i = 0; i < 2; i++) {
      gl.enableVertexAttribArray(i);
      gl.vertexAttribPointer(i, 3, gl.FLOAT, false, 24, i * 12);
    }
    this.count = 0;
    this.instances = new Float32Array(stride * 2048);
    this.buffer = gl.createBuffer();
    gl.bindBuffer(gl.ARRAY_BUFFER, this.buffer);
    let offset = 0;
    for (let i = 2; i < 9; i++) {
      const size = i < 4 ? 4 : 3;
      gl.enableVertexAttribArray(i);
      gl.vertexAttribPointer(i, size, gl.FLOAT, false, stride * 4, offset * 4);
      gl.vertexAttribDivisor(i, 1);
      offset += size;
    }
    gl.bindVertexArray(null);

    this.shadowSize = 2048;
    const target = (w, h, shadow) => {
      const framebuffer = gl.createFramebuffer();
      gl.bindFramebuffer(gl.FRAMEBUFFER, framebuffer);
      function texture(attachment, format, linear) {
        const tex = gl.createTexture();
        gl.bindTexture(gl.TEXTURE_2D, tex);
        gl.texStorage2D(gl.TEXTURE_2D, 1, format, w, h);
        gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_MIN_FILTER, linear ? gl.LINEAR : gl.NEAREST);
        gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_MAG_FILTER, linear ? gl.LINEAR : gl.NEAREST);
        gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_WRAP_S, gl.CLAMP_TO_EDGE);
        gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_WRAP_T, gl.CLAMP_TO_EDGE);
        gl.framebufferTexture2D(gl.FRAMEBUFFER, attachment, gl.TEXTURE_2D, tex, 0);
        return tex;
      }
      const depth = texture(gl.DEPTH_ATTACHMENT, gl.DEPTH_COMPONENT24, false);
      if (shadow) {
        gl.drawBuffers([gl.NONE]);
        gl.readBuffer(gl.NONE);
        return {framebuffer, depth};
      }
      const color = texture(gl.COLOR_ATTACHMENT0, gl.RGBA8, true);
      const normal = texture(gl.COLOR_ATTACHMENT1, gl.RGBA8, false);
      gl.drawBuffers([gl.COLOR_ATTACHMENT0, gl.COLOR_ATTACHMENT1]);
      return {framebuffer, depth, color, normal};
    };
    this.lightBuffer = target(this.shadowSize, this.shadowSize, true);
    this.beauty = target(width, height, false);
  }

  box(center, dimensions, tile, axes = identity, tint = white) {
    const data = this.instances;
    const offset = this.count++ * stride;
    data.set(center, offset);
    data[offset + 3] = tile.index;
    data.set(mul(dimensions, .5), offset + 4);
    data[offset + 7] = tile.kind;
    data.set(typeof tint === 'number' ? rgb(tint) : tint, offset + 8);
    data.set(axes[0], offset + 11);
    data.set(axes[1], offset + 14);
    data.set(axes[2], offset + 17);
    data.set(tile.pixels, offset + 20);
  }

  render(camera, exposureIndex = 0, phase = 0) {
    const {eye, at, focus, flash = zero, strength = 0, aperture = .004, brightness = 1} = camera;
    const gl = this.gl, w = this.canvas.width, h = this.canvas.height;
    const forward = unit(add(at, mul(eye, -1))), right = unit(cross(forward, Y)), up = cross(right, forward);
    const matrix = (a, b, c) => [a[0], b[0], c[0], a[1], b[1], c[1], a[2], b[2], c[2]];
    const view = matrix(right, up, forward);
    const focal = 1 / Math.tan(camera.fov * PI / 360);
    const lens = [focal * h / w, focal];
    const jitter = [((phase * 7) % 11) / 6 / w, ((phase * 3) % 11) / 6 / h];
    this.eye = eye;
    this.project = p => {
      const v = add(p, mul(eye, -1)), scale = 540 * focal / dot(v, forward);
      return [960 + scale * dot(v, right), 540 - scale * dot(v, up)];
    };
    const sun = unit(camera.sun || [.83, 1., -.98]), u = unit(cross(Y, sun));
    const light = matrix(u, cross(sun, u), mul(sun, -1));
    const lightCenter = [5, 0, 0];
    const sample = (program, name, slot, tex) => {
      gl.activeTexture(gl.TEXTURE0 + slot);
      gl.bindTexture(gl.TEXTURE_2D, tex);
      program.set(name, slot);
    };
    gl.bindVertexArray(this.vao);
    gl.bindBuffer(gl.ARRAY_BUFFER, this.buffer);
    gl.bufferData(gl.ARRAY_BUFFER, this.instances.subarray(0, this.count * stride), gl.STREAM_DRAW);
    gl.enable(gl.DEPTH_TEST);
    const draw = (pass, target, shadow) => {
      gl.bindFramebuffer(gl.FRAMEBUFFER, target.framebuffer);
      gl.viewport(0, 0, shadow ? this.shadowSize : w, shadow ? this.shadowSize : h);
      gl.clear(gl.COLOR_BUFFER_BIT | gl.DEPTH_BUFFER_BIT);
      pass.use();
      pass.set('shadow', shadow);
      pass.set('light', light);
      pass.set('lightCenter', lightCenter);
      pass.set('view', view);
      pass.set('eye', eye);
      pass.set('lens', lens);
      gl.activeTexture(gl.TEXTURE4);
      gl.bindTexture(gl.TEXTURE_2D_ARRAY, this.atlas);
      pass.set('pixelsMap', 4);
      if (!shadow) {
        pass.set('jitter', jitter);
        pass.set('sun', sun);
        pass.set('focus', focus);
        pass.set('leadFoot', this.leadFoot ?? [0, -5, 0]);
        pass.set('rivalFoot', this.rivalFoot ?? [0, -5, 0]);
        pass.set('flash', flash);
        pass.set('strength', strength);
        pass.set('emission', camera.emission ?? [1, .06, .02]);
        sample(pass, 'shadowMap', 0, this.lightBuffer.depth);
      }
      gl.drawArraysInstanced(gl.TRIANGLES, 0, this.vertices, this.count);
    };
    draw(this.shadow, this.lightBuffer, true);
    draw(this.solid, this.beauty, false);
    this.leadFoot = this.rivalFoot = null;
    this.count = 0;
    gl.bindVertexArray(null);
    gl.bindFramebuffer(gl.FRAMEBUFFER, null);
    gl.viewport(0, 0, w, h);
    gl.disable(gl.DEPTH_TEST);
    const post = this.post;
    post.use();
    post.set('weight', 1 / (exposureIndex + 1));
    post.set('lens', lens);
    post.set('focalDistance', camera.focalDistance ?? dot(add(at, mul(eye, -1)), forward));
    post.set('aperture', aperture);
    post.set('brightness', brightness);
    sample(post, 'imageMap', 1, this.beauty.color);
    sample(post, 'depthMap', 2, this.beauty.depth);
    sample(post, 'normalMap', 3, this.beauty.normal);
    if (exposureIndex > 0) {
      gl.enable(gl.BLEND);
      gl.blendFunc(gl.SRC_ALPHA, gl.ONE_MINUS_SRC_ALPHA);
    }
    gl.drawArrays(gl.TRIANGLES, 0, 3);
    gl.disable(gl.BLEND);
  }
}
