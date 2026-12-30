// Other ways to write a shader, for graphics drivers that fall over the way it is. Used by gentle.js, and by the trial that finds the one that works.
const shaders = (() => {
  const v3 = f => /^\s*#version 300 es/.test(f), bare = f => f.replace(/\/\*[\s\S]*?\*\/|\/\/.*/g, '');
  /** The same shape in one colour, or for a pass over the whole picture, the picture as it was. */
  const flat = f => {
    const one = { float: '1.0', vec2: 'vec2(1.0)', vec3: 'vec3(0.6)', vec4: 'c', int: '1', ivec2: 'ivec2(1)', ivec3: 'ivec3(1)', ivec4: 'ivec4(1)', uint: '1u', uvec2: 'uvec2(1u)', uvec3: 'uvec3(1u)', uvec4: 'uvec4(1u)' };
    const code = bare(f), three = v3(f), pass = /uniform\s+(\w+\s+)?sampler2D\s+tDiffuse\s*;/.test(code) && /(varying|in)\s+(\w+\s+)?vec2\s+vUv\s*;/.test(code);
    const outs = new Map(); if (three) for (const m of code.matchAll(/(layout\s*\([^)]*\)\s*)?\bout\s+(?:(?:highp|mediump|lowp)\s+)?(\w+)\s+(\w+)\s*;/g)) if (one[m[2]] && !outs.has(m[3])) outs.set(m[3], m);
    // Beside a colour, there may be a normal, and how rough and how metallic it is.
    const value = m => m[2] !== 'vec4' ? one[m[2]] : outs.size > 1 && /n(o)?rm|normal/i.test(m[3]) ? 'vec4(0.5, 0.5, 1.0, 1.0)' : outs.size > 1 && /orm|rough/i.test(m[3]) ? 'vec4(1.0, 0.8, 0.0, 0.5)' : 'c';
    return (three ? '#version 300 es\n' : '') + 'precision highp float;\nprecision highp int;\n' + (pass ? `uniform sampler2D tDiffuse;\n${three ? 'in' : 'varying'} vec2 vUv;\n` : '') + [...outs.values()].map(m => `${m[1] || ''}out highp ${m[2]} ${m[3]};\n`).join('')
      + `void main() { vec4 c = ${pass ? `texture${three ? '' : '2D'}(tDiffuse, vUv)` : 'vec4(0.6, 0.6, 0.65, 1.0)'}; ${three ? [...outs.values()].map(m => `${m[3]} = ${value(m)};`).join(' ') : 'gl_FragColor = c;'} }`;
  };
  const none = f => v3(f) ? ['#version 300 es\nvoid main() { gl_Position = vec4(2.0, 2.0, 2.0, 1.0); }', '#version 300 es\nprecision highp float;\nout vec4 c;\nvoid main() { c = vec4(0.0); }'] : ['void main() { gl_Position = vec4(2.0, 2.0, 2.0, 1.0); }', 'precision highp float;\nvoid main() { gl_FragColor = vec4(0.0); }'];

  /** A number handed in only so that loops stay loops becomes a plain number. */
  const fixed = f => f.replace(/uniform\s+int\s+uOne\s*;/, 'const int uOne = 1;');
  /** Short loops over one statement, written out. */
  const unrolled = f => f.replace(/for\s*\(\s*int\s+(\w+)\s*=\s*0\s*;\s*\1\s*<\s*([1-8])(\s*\*\s*uOne)?\s*;\s*\1\s*\+\+\s*\)\s*([^;{}]+;)/g, (_, i, n, u, s) => { let t = ''; for (let k = 0; k < +n; k++) t += s.replace(new RegExp(`\\b${i}\\b`, 'g'), k) + ' '; return `{ ${t}}` });
  /** Lists handed to functions to be filled in are kept outside of them instead. */
  const shared = f => {
    const seen = new Map(), users = new Set(); const at = /,\s*inout\s+(\w+)\s+(\w+)\[(\d+)\]/g;
    f.replace(/\bvoid\s+(\w+)\s*\(([^)]*)\)\s*\{/g, (_, n, args) => { for (const m of args.matchAll(at)) { seen.set(m[2], m); users.add(n) } }); if (!seen.size) return f;
    const names = [...seen.keys()]; let t = f.replace(at, '');
    for (const m of seen.values()) t = t.replace(new RegExp(`\\b${m[1]}\\s+${m[2]}\\[${m[3]}\\]\\s*;`, 'g'), '');
    t = t.replace(new RegExp(`\\b(${[...users].join('|')})\\(([^(){};]*)\\)\\s*;`, 'g'), (_, n, a) => `${n}(${a.split(',').filter(x => !names.includes(x.trim())).join(',')});`);
    const first = t.search(new RegExp(`\\bvoid\\s+(${[...users].join('|')})\\s*\\(`)); return t.slice(0, first) + [...seen.values()].map(m => `${m[1]} ${m[2]}[${m[3]}];\n`).join('') + t.slice(first);
  };
  /** Small tables of numbers become a row of questions. */
  const asked = f => {
    let t = f; const made = new Set();
    t = t.replace(/\b(?:const\s+)?(int|float)\s+(\w+)\[(\d+)\]\s*=\s*\1\[\d*\]\s*\(([^()]*)\)\s*;/g, (_, ty, n, c, l) => { made.add(`${ty} ${n}_at(int i) { ${l.split(',').map((x, i, a) => i < a.length - 1 ? `if (i <= ${i}) return ${x.trim()};` : `return ${x.trim()};`).join(' ')} }\n`); return '' });
    if (!made.size || new Set([...made].map(m => m.split('(')[0])).size !== made.size) return f;
    for (const m of made) { const n = m.split(' ')[1].split('_at(')[0]; t = t.replace(new RegExp(`(?<!int |float )\\b${n}\\[([^\\][]*)\\]`, 'g'), `${n}_at($1)`) }
    const p = t.search(/\n(?=(?:float|int|uint|vec\d|ivec\d|uvec\d|void)\s+\w+\s*\([^)]*\)\s*\{)/); return p < 0 ? f : t.slice(0, p + 1) + [...made].join('') + t.slice(p + 1);
  };
  /** Of a long choice by number, only one part. What is left out keeps what it started with. */
  const part = (f, low) => { const all = [...f.matchAll(/else\s+if\s*\(\s*(\w+)\s*==\s*(\d+)\s*\)\s*[^;{}]+;/g)]; if (all.length < 6) return f; const mid = all.map(m => +m[2]).sort((a, b) => a - b)[all.length >> 1]; let t = f; for (const m of all) if ((+m[2] < mid) !== low) t = t.replace(m[0], ''); return t };

  /** From how it was written to nothing at all: [vertex, fragment], or null where that is no different from one before. */
  const versions = (v, f) => {
    const plain = asked(shared(unrolled(f))), all = [f, unrolled(f), shared(unrolled(f)), plain, fixed(f), fixed(unrolled(f)), fixed(plain), part(plain, true), part(plain, false)], seen = new Set();
    return [...all.map(x => seen.has(x) ? null : (seen.add(x), [v, x])), [v, flat(f)], none(f)];
  };
  return { versions, last: 10 };
})();
