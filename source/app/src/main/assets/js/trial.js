// Has the graphics driver take one shader, version k of it, all the way to a drawing. 1: it can, 2: it says no. Otherwise nobody is left to answer.
const trials = {};
function trial(v, f, k) {
  const x = shaders.versions(v, f)[k]; if (!x) return 2;
  const three = /^\s*#version 300 es/.test(f), g = trials[three] ??= document.createElement('canvas').getContext(three ? 'webgl2' : 'webgl', { antialias: false }); if (!g || g.isContextLost()) return 0;
  for (const e of g.getSupportedExtensions()) if (!/parallel|lose/i.test(e)) g.getExtension(e);
  const p = g.createProgram(), s = [[g.VERTEX_SHADER, x[0]], [g.FRAGMENT_SHADER, x[1]]].map(([t, c]) => { const h = g.createShader(t); g.shaderSource(h, c); g.compileShader(h); g.getShaderParameter(h, g.COMPILE_STATUS); g.attachShader(p, h); return h });
  g.linkProgram(p); const ok = g.getProgramParameter(p, g.LINK_STATUS);
  if (ok) { g.useProgram(p); g.viewport(0, 0, 1, 1); g.drawArrays(g.TRIANGLES, 0, 3); g.readPixels(0, 0, 1, 1, g.RGBA, g.UNSIGNED_BYTE, new Uint8Array(4)) }
  for (const h of s) g.deleteShader(h); g.useProgram(null); g.deleteProgram(p); while (g.getError()) if (g.isContextLost()) return 0;
  return ok ? 1 : 2;
}
