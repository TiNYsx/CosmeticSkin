/*
 * CosmeticSkin Shader - Blockbench plugin
 *
 * - Texture property "CosmeticSkin skin id": marks a texture as a shader skin (the faces using it get the shader).
 * - "CosmeticSkin Settings": id, display name, slot, permission, variants and your GLSL effects.
 * - "Shader Preview": a live preview window that runs your GLSL on the model's shader faces.
 * - "Export to CosmeticSkin": writes the .bbmodel straight into plugins/CosmeticSkin/bbmodels
 *   (set the folder once). The server plugin picks it up automatically.
 *
 * Effects use the same contract as the server plugin's effects.glsl:
 *     vec3 my_effect(vec2 uv, float time) { ... }      // uv: 0..1 over the face texture, time: seconds
 * Helpers available in game and in the preview: hash21, valueNoise, fbm, rotate2, spectrum.
 *
 * NOTE: the preview is an approximation of the in-game shader (no lighting, fog or view-angle effects).
 * Written against the Blockbench 4.x plugin API; see README for what to check if a Blockbench update breaks it.
 */
(function () {
   'use strict';

   const PLUGIN_ID = 'cosmeticskin_shader';
   const DEFAULT_EFFECT = [
      'vec3 my_effect(vec2 uv, float time) {',
      '  float wave = 0.5 + 0.5 * sin(uv.x * 10.0 + time * 2.0);',
      '  return mix(vec3(0.1, 0.0, 0.3), vec3(0.2, 0.9, 1.0), wave);',
      '}',
      ''
   ].join('\n');

   // Helpers that exist in the in-game shader (hash21/valueNoise/fbm) or in the bundled effects.glsl (rotate2/spectrum).
   const HELPERS = {
      hash21: 'float hash21(vec2 p){p=fract(p*vec2(123.34,456.21));p+=dot(p,p+45.32);return fract(p.x*p.y);}',
      valueNoise: 'float valueNoise(vec2 p){vec2 i=floor(p);vec2 f=fract(p);f=f*f*(3.0-2.0*f);return mix(mix(hash21(i),hash21(i+vec2(1.0,0.0)),f.x),mix(hash21(i+vec2(0.0,1.0)),hash21(i+vec2(1.0,1.0)),f.x),f.y);}',
      fbm: 'float fbm(vec2 p){float v=0.0;float a=0.5;for(int o=0;o<4;o++){v+=valueNoise(p)*a;p=p*2.03+vec2(17.1,9.2);a*=0.5;}return v;}',
      rotate2: 'mat2 rotate2(float a){float s=sin(a);float c=cos(a);return mat2(c,-s,s,c);}',
      spectrum: 'vec3 spectrum(float v){return 0.52+0.48*cos(6.2831853*(v+vec3(0.0,0.33,0.67)));}',
      cskinViewNormal: 'vec3 cskinViewNormal(){return vec3(0.0,0.0,1.0);}',
      cskinViewDirectionNormalized: 'vec3 cskinViewDirectionNormalized(){return vec3(0.0,0.0,1.0);}',
      cskinViewFacing: 'float cskinViewFacing(){return 1.0;}'
   };
   // Two shapes: vec3 name(vec2 uv, float time) paints the face; vec4 name(vec4 base, vec2 uv, float time) filters the texture.
   const EFFECT_FN = /\bvec3\s+([a-z][a-z0-9_]*)\s*\(\s*vec2\s+uv\s*,\s*float\s+time\s*\)\s*\{|\bvec4\s+([a-z][a-z0-9_]*)\s*\(\s*vec4\s+base\s*,\s*vec2\s+uv\s*,\s*float\s+time\s*\)\s*\{/g;
   const FORBIDDEN = /(^\s*#(?:version|moj_import))|\buniform\b|\blayout\s*\(|\bvoid\s+main\s*\(|\bsampler(?:1D|2D|3D|Cube)\b/m;

   // Face corner order = vanilla FaceBakery; uv corners are (u1,v1),(u1,v2),(u2,v2),(u2,v1).
   const FACES = {
      down:  (x1, y1, z1, x2, y2, z2) => [[x1, y1, z2], [x1, y1, z1], [x2, y1, z1], [x2, y1, z2]],
      up:    (x1, y1, z1, x2, y2, z2) => [[x1, y2, z1], [x1, y2, z2], [x2, y2, z2], [x2, y2, z1]],
      north: (x1, y1, z1, x2, y2, z2) => [[x2, y2, z1], [x2, y1, z1], [x1, y1, z1], [x1, y2, z1]],
      south: (x1, y1, z1, x2, y2, z2) => [[x1, y2, z2], [x1, y1, z2], [x2, y1, z2], [x2, y2, z2]],
      west:  (x1, y1, z1, x2, y2, z2) => [[x1, y2, z1], [x1, y1, z1], [x1, y1, z2], [x1, y2, z2]],
      east:  (x1, y1, z1, x2, y2, z2) => [[x2, y2, z2], [x2, y1, z2], [x2, y1, z1], [x2, y2, z1]]
   };

   let skinProperty, actions = [], previewState = null, codecHandlers = [], viewportBackup = null;

   // ---------------------------------------------------------------- settings stored in the .bbmodel

   function defaults() {
      return { id: '', display_name: '', slot: 'HAT', permission: '', variants: '', effects_source: DEFAULT_EFFECT };
   }

   function settings() {
      if (typeof Project === 'undefined' || !Project) return defaults();
      if (!Project.cosmeticskin) Project.cosmeticskin = defaults();
      return Project.cosmeticskin;
   }

   function effectNames(source) {
      const names = [];
      let m;
      EFFECT_FN.lastIndex = 0;
      while ((m = EFFECT_FN.exec(source)) !== null) names.push(m[1] || m[2]);
      return names;
   }

   function validateSource(source) {
      const stripped = source.replace(/\/\*[\s\S]*?\*\//g, '').replace(/\/\/.*$/gm, '');
      const bad = stripped.match(FORBIDDEN);
      if (bad) return 'Forbidden declaration "' + bad[0].trim() + '" (the server plugin provides the shader frame).';
      let depth = 0;
      for (const ch of stripped) {
         if (ch === '{') depth++;
         if (ch === '}' && --depth < 0) return 'Unbalanced braces.';
      }
      if (depth !== 0) return 'Unbalanced braces.';
      if (effectNames(stripped).length === 0 && stripped.trim().length > 0) {
         return 'No function with the signature vec3 name(vec2 uv, float time) or vec4 name(vec4 base, vec2 uv, float time) found.';
      }
      return null;
   }

   function slug(text) {
      return String(text || '').toLowerCase().replace(/[^a-z0-9._-]+/g, '_').replace(/^_+|_+$/g, '');
   }

   function serializeSettings() {
      const s = settings();
      const out = {
         id: slug(s.id || (Project && Project.name) || 'cosmetic'),
         display_name: s.display_name || (Project && Project.name) || '',
         slot: s.slot || 'HAT',
         effects_source: (s.effects_source || '').trim()
      };
      if (s.permission) out.permission = s.permission;
      const variants = String(s.variants || '').split(',').map(v => slug(v.trim())).filter(Boolean);
      if (variants.length) out.variants = variants;
      return out;
   }

   // ---------------------------------------------------------------- dialogs

   function openSettingsDialog() {
      if (!Project) { Blockbench.showQuickMessage('Open or create a project first.'); return; }
      const s = settings();
      new Dialog({
         id: 'cosmeticskin_settings',
         title: 'CosmeticSkin Settings',
         width: 760,
         form: {
            id: { label: 'Cosmetic id', type: 'text', value: s.id || slug(Project.name), description: 'lowercase letters, digits, . _ -' },
            display_name: { label: 'Display name', type: 'text', value: s.display_name || Project.name },
            slot: { label: 'Slot', type: 'select', value: s.slot || 'HAT', options: { HAT: 'Hat', BACKPACK: 'Backpack / body', BALLOON: 'Balloon', OFFHAND: 'Off-hand', MAINHAND: 'Main hand', CHESTPLATE: 'Chestplate', LEGGINGS: 'Leggings', BOOTS: 'Boots', ACCESSORY: 'Accessory' } },
            permission: { label: 'Permission (optional)', type: 'text', value: s.permission || '' },
            variants: { label: 'Variants to hand out (optional)', type: 'text', value: s.variants || '',
               description: 'Comma-separated skin ids / effect names. Empty = every shader texture and every effect.' },
            effects_source: { label: 'GLSL effects', type: 'textarea', value: s.effects_source || DEFAULT_EFFECT, height: 300,
               description: 'Every vec3 name(vec2 uv, float time) becomes a skin that paints the whole face. A vec4 name(vec4 base, vec2 uv, float time) filters the cosmetic\'s own texture instead (base = its pixel, keep base.a to keep transparency). Helpers allowed. No #version, uniforms or main().' }
         },
         onConfirm(form) {
            const problem = validateSource(form.effects_source || '');
            if (problem) { Blockbench.showMessageBox({ title: 'GLSL problem', message: problem }); return false; }
            Object.assign(settings(), form);
            Blockbench.showQuickMessage('CosmeticSkin settings saved with the project.', 1500);
         }
      }).show();
   }

   // ---------------------------------------------------------------- preview (own three.js scene, independent of the viewport)

   function isFilterEffect(source, effectName) {
      return new RegExp('\\bvec4\\s+' + effectName + '\\s*\\(\\s*vec4\\s+base\\b').test(source);
   }

   // "_mark" method: <name>.png is shown on the model, <name>_mark.png (same size, never on a face) is magenta where effects appear.
   function stripPng(name) { return String(name || '').replace(/\.png$/i, ''); }
   function markPartnerOf(texture) {
      if (!texture) return null;
      const wanted = stripPng(texture.name) + '_mark';
      return Texture.all.find(other => other !== texture && stripPng(other.name) === wanted) || null;
   }
   function isMarkTexture(texture) { return !!texture && /_mark$/i.test(stripPng(texture.name)); }

   function toThreeTexture(texture) {
      const source = texture && (texture.canvas || texture.img);
      if (!source) return null;
      const result = new THREE.CanvasTexture(source);
      result.magFilter = THREE.NearestFilter;
      result.minFilter = THREE.NearestFilter;
      result.flipY = false;
      result.needsUpdate = true;
      return result;
   }

   // The texture the preview recolours: the given one, else a marked texture, else the shader texture, else the first one.
   function previewBase(texture) {
      return texture || Texture.all.find(t => !isMarkTexture(t) && markPartnerOf(t)) || Texture.all.find(isShaderTexture) || Texture.all.find(t => !isMarkTexture(t)) || Texture.all[0];
   }
   function baseTextureUniform(texture) {
      let result = null;
      try { result = toThreeTexture(previewBase(texture)); } catch (e) { console.warn('[cosmeticskin] could not read the texture for the preview', e); }
      return { value: result };
   }
   function markTextureUniform(texture) {
      let result = null;
      try { result = toThreeTexture(markPartnerOf(previewBase(texture))); } catch (e) { console.warn('[cosmeticskin] could not read the mark texture', e); }
      return { value: result };
   }

   function buildFragment(source, effectName, hasMark) {
      let prelude = '';
      for (const name of Object.keys(HELPERS)) {
         const defined = new RegExp('\\b(?:float|vec2|vec3|mat2)\\s+' + name + '\\s*\\(').test(source);
         if (!defined) prelude += HELPERS[name] + '\n';
      }
      if (isFilterEffect(source, effectName)) {
         return 'precision highp float;\nvarying vec2 vUv;\nuniform float time;\nuniform sampler2D baseTex;\n' + prelude + source +
            '\nvoid main(){ vec4 base = texture2D(baseTex, vUv); vec4 c = ' + effectName + '(base, vUv, time);' +
            ' if (c.a < 0.1) discard; gl_FragColor = vec4(clamp(c.rgb, 0.0, 8.0), 1.0); }';
      }
      if (hasMark) {
         // effect only on the magenta pixels of the _mark texture; everything else stays as drawn
         return 'precision highp float;\nvarying vec2 vUv;\nuniform float time;\nuniform sampler2D baseTex;\nuniform sampler2D markTex;\n' + prelude + source +
            '\nvoid main(){ vec4 base = texture2D(baseTex, vUv); vec4 m = texture2D(markTex, vUv);' +
            ' float key = (1.0 - smoothstep(0.05, 0.25, distance(m.rgb, vec3(1.0, 0.0, 1.0)))) * m.a;' +
            ' if (base.a < 0.1) discard;' +
            ' gl_FragColor = vec4(mix(base.rgb, clamp(' + effectName + '(vUv, time), 0.0, 8.0), key), 1.0); }';
      }
      return 'precision highp float;\nvarying vec2 vUv;\nuniform float time;\n' + prelude + source +
         '\nvoid main(){ gl_FragColor = vec4(clamp(' + effectName + '(vUv, time), 0.0, 8.0), 1.0); }';
   }

   function isShaderTexture(texture) {
      if (!texture) return false;
      return !!(texture && (texture.cosmeticskin_skin || (!isMarkTexture(texture) && markPartnerOf(texture))));
   }

   function buildModelGroup(shaderMaterial) {
      const resW = (Project.texture_width || 16), resH = (Project.texture_height || 16);
      const root = new THREE.Group();
      const plain = new THREE.MeshBasicMaterial({ color: 0x59606b, side: THREE.DoubleSide });
      const anySkin = Texture.all.some(isShaderTexture);
      for (const cube of Cube.all) {
         if (cube.export === false) continue;
         const [x1, y1, z1] = cube.from, [x2, y2, z2] = cube.to;
         const pivot = new THREE.Group();
         const origin = cube.origin || [8, 8, 8];
         pivot.position.set(origin[0] - 8, origin[1], origin[2] - 8);
         const rot = cube.rotation || [0, 0, 0];
         pivot.rotation.set(THREE.MathUtils.degToRad(rot[0]), THREE.MathUtils.degToRad(rot[1]), THREE.MathUtils.degToRad(rot[2]), 'ZYX');
         for (const dir of Object.keys(FACES)) {
            const face = cube.faces && cube.faces[dir];
            if (!face || !face.uv || (face.texture === null || face.texture === false)) continue;
            const texture = face.getTexture ? face.getTexture() : null;
            const shaded = anySkin ? isShaderTexture(texture) : true;
            const corners = FACES[dir](x1, y1, z1, x2, y2, z2);
            const [u1, v1, u2, v2] = face.uv.map((v, i) => v / (i % 2 === 0 ? resW : resH));
            const uvs = [[u1, v1], [u1, v2], [u2, v2], [u2, v1]];
            const positions = [], uvArray = [];
            for (const index of [0, 1, 2, 0, 2, 3]) {
               const c = corners[index];
               positions.push(c[0] - 8 - pivot.position.x, c[1] - pivot.position.y, c[2] - 8 - pivot.position.z);
               uvArray.push(uvs[index][0], uvs[index][1]);
            }
            const geometry = new THREE.BufferGeometry();
            geometry.setAttribute('position', new THREE.Float32BufferAttribute(positions, 3));
            geometry.setAttribute('uv', new THREE.Float32BufferAttribute(uvArray, 2));
            pivot.add(new THREE.Mesh(geometry, shaded ? shaderMaterial : plain));
         }
         root.add(pivot);
      }
      return root;
   }

   function openPreview() {
      if (!Project) { Blockbench.showQuickMessage('Open or create a project first.'); return; }
      const source = (settings().effects_source || '').trim();
      const names = effectNames(source);
      if (!names.length) { Blockbench.showMessageBox({ title: 'Nothing to preview', message: 'Open CosmeticSkin Settings and write at least one effect function.' }); return; }
      const problem = validateSource(source);
      if (problem) { Blockbench.showMessageBox({ title: 'GLSL problem', message: problem }); return; }

      const host = 'cosmeticskin_preview_host';
      const dialog = new Dialog({
         id: 'cosmeticskin_preview',
         title: 'Shader Preview',
         width: 640,
         lines: [
            '<div style="display:flex;gap:8px;align-items:center;margin-bottom:6px">' +
            '<label>Effect</label><select id="cosmeticskin_effect_select" style="flex:1">' +
            names.map(n => '<option value="' + n + '">' + n + '</option>').join('') +
            '</select></div>' +
            '<div id="' + host + '" style="width:100%;height:420px;background:#14161a;border-radius:4px;overflow:hidden"></div>' +
            '<pre id="cosmeticskin_preview_log" style="color:#e66;white-space:pre-wrap;max-height:90px;overflow:auto;margin:6px 0 0"></pre>' +
            '<p style="opacity:.7;margin:4px 0 0">Drag to rotate. Approximate preview: no lighting, fog or view-angle effects.</p>'
         ],
         buttons: ['Close'],
         onClose() { disposePreview(); }
      });
      dialog.show();
      setTimeout(() => startPreview(source, names, host), 50);
   }

   function startPreview(source, names, hostId) {
      const host = document.getElementById(hostId);
      const select = document.getElementById('cosmeticskin_effect_select');
      const log = document.getElementById('cosmeticskin_preview_log');
      if (!host || !select) return;
      const width = host.clientWidth || 600, height = host.clientHeight || 420;
      const renderer = new THREE.WebGLRenderer({ antialias: true });
      renderer.setSize(width, height);
      host.appendChild(renderer.domElement);
      const scene = new THREE.Scene();
      const camera = new THREE.PerspectiveCamera(40, width / height, 0.1, 500);
      camera.position.set(0, 14, 48);
      camera.lookAt(0, 10, 0);
      const state = { renderer, scene, camera, running: true, material: null, group: null, yaw: 0.6, pitch: 0.15, drag: null };
      previewState = state;

      const compile = (effect) => {
         if (state.group) scene.remove(state.group);
         if (state.material) state.material.dispose();
         const material = new THREE.ShaderMaterial({
            uniforms: { time: { value: 0 }, baseTex: baseTextureUniform(), markTex: markTextureUniform() },
            vertexShader: 'varying vec2 vUv; void main(){ vUv = uv; gl_Position = projectionMatrix * modelViewMatrix * vec4(position, 1.0); }',
            fragmentShader: buildFragment(source, effect, !!markTextureUniform().value),
            side: THREE.DoubleSide
         });
         state.material = material;
         state.group = buildModelGroup(material);
         scene.add(state.group);
         log.textContent = '';
      };
      select.addEventListener('change', () => compile(select.value));
      compile(names[0]);

      const el = renderer.domElement;
      el.addEventListener('pointerdown', e => { state.drag = [e.clientX, e.clientY]; el.setPointerCapture(e.pointerId); });
      el.addEventListener('pointerup', () => { state.drag = null; });
      el.addEventListener('pointermove', e => {
         if (!state.drag) return;
         state.yaw += (e.clientX - state.drag[0]) * 0.01;
         state.pitch = Math.max(-1.2, Math.min(1.2, state.pitch + (e.clientY - state.drag[1]) * 0.01));
         state.drag = [e.clientX, e.clientY];
      });

      const start = performance.now();
      const frame = () => {
         if (!state.running) return;
         state.material.uniforms.time.value = (performance.now() - start) / 1000;
         state.group.rotation.set(state.pitch, state.yaw, 0);
         state.group.position.y = 0;
         renderer.render(scene, camera);
         const error = renderer.info && renderer.info.programs && renderer.info.programs.length === 0 ? 'Shader failed to compile (see the browser console).' : '';
         if (error) log.textContent = error;
         requestAnimationFrame(frame);
      };
      frame();
   }

   function disposePreview() {
      if (!previewState) return;
      previewState.running = false;
      try { previewState.renderer.dispose(); } catch (e) { /* ignore */ }
      previewState = null;
   }

   // ---------------------------------------------------------------- export

   function exportFolder() {
      try { return localStorage.getItem('cosmeticskin_export_folder') || ''; } catch (e) { return ''; }
   }

   function compileProject() {
      // Codecs.project.compile() fills model.cosmeticskin through our compile hook; make sure textures carry their pixels.
      const text = Codecs.project.compile({ compressed: false });
      const model = JSON.parse(text);
      (model.textures || []).forEach((entry, index) => {
         const texture = Texture.all[index];
         if (texture && !entry.source) {
            const data = texture.getBase64 ? texture.getBase64() : '';
            if (data) entry.source = data.startsWith('data:') ? data : 'data:image/png;base64,' + data;
         }
      });
      return JSON.stringify(model);
   }

   function exportToFolder() {
      if (!Project) { Blockbench.showQuickMessage('Open or create a project first.'); return; }
      const problem = validateSource(settings().effects_source || '');
      if (problem) { Blockbench.showMessageBox({ title: 'GLSL problem', message: problem }); return; }
      if (!Texture.all.some(isShaderTexture) && !effectNames(settings().effects_source || '').length) {
         Blockbench.showMessageBox({ title: 'Nothing to shade', message: 'Mark a texture as a shader skin (texture properties) or write an effect in CosmeticSkin Settings.' });
         return;
      }
      const folder = exportFolder();
      const name = serializeSettings().id + '.bbmodel';
      if (folder && typeof require === 'function') {
         const path = require('path').join(folder, name);
         Blockbench.writeFile(path, { content: compileProject(), savetype: 'text' }, () => {
            Blockbench.showQuickMessage('Exported to ' + path + ' - the server will import it automatically.', 3000);
         });
      } else {
         Blockbench.export({ type: 'Blockbench project', extensions: ['bbmodel'], name: name, content: compileProject(), savetype: 'text' });
      }
   }

   function chooseExportFolder() {
      if (typeof Blockbench.pickDirectory !== 'function') {
         Blockbench.showMessageBox({ title: 'Desktop only', message: 'Choosing a folder needs the Blockbench desktop app. In the browser, "Export to CosmeticSkin" downloads the file instead.' });
         return;
      }
      const picked = Blockbench.pickDirectory({ title: 'Select plugins/CosmeticSkin/bbmodels' });
      if (picked) {
         try { localStorage.setItem('cosmeticskin_export_folder', picked); } catch (e) { /* ignore */ }
         Blockbench.showQuickMessage('Export folder: ' + picked, 2500);
      }
   }

   // ---------------------------------------------------------------- experimental: shade the real viewport

   function toggleViewportPreview() {
      try {
         if (viewportBackup) { restoreViewport(); return; }
         const names = effectNames(settings().effects_source || '');
         if (!names.length) { Blockbench.showQuickMessage('Write an effect in CosmeticSkin Settings first.'); return; }
         // one material per shader texture, so each marked texture shows its own picture and mask
         viewportBackup = { entries: [], materials: [], running: true };
         Texture.all.filter(isShaderTexture).forEach(texture => {
            const previous = Project.materials && Project.materials[texture.uuid];
            if (!previous) return;
            const material = new THREE.ShaderMaterial({
               uniforms: { time: { value: 0 }, baseTex: baseTextureUniform(texture), markTex: markTextureUniform(texture) },
               vertexShader: 'varying vec2 vUv; void main(){ vUv = uv; gl_Position = projectionMatrix * modelViewMatrix * vec4(position, 1.0); }',
               fragmentShader: buildFragment(settings().effects_source, names[0], !!markPartnerOf(texture)),
               side: THREE.DoubleSide, transparent: false
            });
            viewportBackup.entries.push([texture.uuid, previous]);
            viewportBackup.materials.push(material);
            Project.materials[texture.uuid] = material;
         });
         if (!viewportBackup.entries.length) { viewportBackup = null; Blockbench.showQuickMessage('No shader textures found (set the "CosmeticSkin skin id" property on a texture).'); return; }
         Canvas.updateAllFaces && Canvas.updateAllFaces();
         const start = performance.now();
         const tick = () => {
            if (!viewportBackup || !viewportBackup.running) return;
            viewportBackup.materials.forEach(m => { m.uniforms.time.value = (performance.now() - start) / 1000; });
            Canvas.updateAllFaces && Canvas.updateAllFaces();
            setTimeout(tick, 66);
         };
         tick();
         Blockbench.showQuickMessage('Viewport shader preview ON (experimental). Run the action again to turn it off.', 2500);
      } catch (error) {
         console.error('[cosmeticskin] viewport preview failed', error);
         restoreViewport();
         Blockbench.showQuickMessage('Viewport preview is not supported by this Blockbench version. Use "Shader Preview" instead.', 3500);
      }
   }

   function restoreViewport() {
      if (!viewportBackup) return;
      viewportBackup.running = false;
      try {
         viewportBackup.entries.forEach(([uuid, material]) => { Project.materials[uuid] = material; });
         (viewportBackup.materials || []).forEach(m => m.dispose());
         Canvas.updateAllFaces && Canvas.updateAllFaces();
      } catch (error) { console.error(error); }
      viewportBackup = null;
   }

   // ---------------------------------------------------------------- skin id without relying on the texture properties dialog

   function selectedTexture() {
      try {
         if (Texture.selected) return Texture.selected;
         const all = Texture.all || [];
         return all.length === 1 ? all[0] : null;
      } catch (e) { return null; }
   }

   function setSkinIdOfSelectedTexture() {
      const texture = selectedTexture();
      if (!texture) { Blockbench.showMessageBox({ title: 'Select a texture', message: 'Click the texture in the Textures panel first, then run this action again.' }); return; }
      new Dialog({
         id: PLUGIN_ID + '_skin_id',
         title: 'CosmeticSkin skin id - ' + texture.name,
         form: {
            skin_id: { label: 'Skin id', type: 'text', value: texture.cosmeticskin_skin || '',
               description: 'Use "default" for the texture a filter effect should recolour. Leave empty to make it a normal texture. Lowercase letters, digits, _ . -' }
         },
         onConfirm(form) {
            const value = String(form.skin_id || '').trim().toLowerCase().replace(/[^a-z0-9._-]/g, '_');
            try { Undo.initEdit({ textures: [texture] }); } catch (e) { /* older versions */ }
            texture.cosmeticskin_skin = value;
            try { Undo.finishEdit('Set CosmeticSkin skin id'); } catch (e) { /* ignore */ }
            Blockbench.showQuickMessage(value ? 'Skin id "' + value + '" set on ' + texture.name + '. Save and export again.' : 'Skin id cleared on ' + texture.name, 2500);
         }
      }).show();
   }

   // ---------------------------------------------------------------- registration

   Plugin.register(PLUGIN_ID, {
      title: 'CosmeticSkin Shader',
      author: 'tinysx',
      description: 'Mark shader textures, write GLSL effects, preview them live and export a .bbmodel the CosmeticSkin server plugin imports automatically.',
      icon: 'auto_awesome',
      version: '0.1.2',
      variant: 'both',
      min_version: '4.8.0',
      tags: ['Minecraft: Java Edition', 'Shaders'],
      onload() {
         skinProperty = new Property(Texture, 'string', 'cosmeticskin_skin', {
            label: 'CosmeticSkin skin id',
            description: 'Set an id (e.g. gold) to make this texture a shader skin. Leave empty for a normal texture.',
            exposed: true,
            default: ''
         });

         const handlerCompile = ({ model }) => { if (model) model.cosmeticskin = serializeSettings(); };
         const handlerParse = ({ model }) => {
            if (model && model.cosmeticskin && Project) {
               const stored = model.cosmeticskin;
               Project.cosmeticskin = Object.assign(defaults(), stored, { variants: (stored.variants || []).join ? stored.variants.join(', ') : stored.variants || '' });
            }
         };
         Codecs.project.on('compile', handlerCompile);
         Codecs.project.on('parse', handlerParse);
         codecHandlers = [['compile', handlerCompile], ['parse', handlerParse]];

         const make = (id, name, icon, click, keybind) => {
            const action = new Action(PLUGIN_ID + '_' + id, { name, icon, category: 'tools', click, keybind });
            actions.push(action);
            return action;
         };
         const skinIdAction = make('skin_id', 'CosmeticSkin: Set Skin ID of Selected Texture', 'label', setSkinIdOfSelectedTexture);
         try { Texture.prototype.menu.addAction(skinIdAction, 3); } catch (e) { /* the Tools > CosmeticSkin menu entry still works */ }
         const settingsAction = make('settings', 'CosmeticSkin Settings', 'settings', openSettingsDialog);
         const previewAction = make('preview', 'CosmeticSkin Shader Preview', 'visibility', openPreview);
         const viewportAction = make('viewport', 'CosmeticSkin Viewport Preview (experimental)', 'blur_on', toggleViewportPreview);
         const exportAction = make('export', 'Export to CosmeticSkin', 'upload', exportToFolder, new Keybind({ key: 'e', ctrl: true, alt: true }));
         const folderAction = make('folder', 'Set CosmeticSkin Export Folder', 'folder_open', chooseExportFolder);
         MenuBar.addAction(new Action(PLUGIN_ID + '_menu', {
            name: 'CosmeticSkin', icon: 'auto_awesome', children: [settingsAction, skinIdAction, previewAction, viewportAction, '_', exportAction, folderAction]
         }), 'tools');
      },
      onunload() {
         disposePreview();
         restoreViewport();
         codecHandlers.forEach(([event, fn]) => Codecs.project.removeListener(event, fn));
         codecHandlers = [];
         actions.forEach(action => action.delete());
         actions = [];
         if (skinProperty) skinProperty.delete();
         MenuBar.removeAction && MenuBar.removeAction('tools.' + PLUGIN_ID + '_menu');
      }
   });
})();
