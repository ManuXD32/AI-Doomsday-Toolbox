```html
<!DOCTYPE html><html><head><script type="importmap">{"imports":{"three":"https://cdn.jsdelivr.net/npm/three@0.165.0/build/three.module.js","three/addons/":"https://cdn.jsdelivr.net/npm/three@0.165.0/examples/jsm/"}}</script></head><body>
<script type="module">
import { OrbitControls } from 'https://cdn.jsdelivr.net/npm/three@0.165.0/examples/jsm/controls/OrbitControls.js';
import * as THREE from 'three';
const scene = new THREE.Scene(); const camera = new THREE.PerspectiveCamera(60, innerWidth/innerHeight, .1, 100); camera.position.set(0,2,6);
const renderer = new THREE.WebGLRenderer(); renderer.setSize(innerWidth, innerHeight); document.body.appendChild(renderer.domElement);
const c = new OrbitControls(camera, renderer.domElement); window.__orbit = typeof OrbitControls; window.__rev = THREE.REVISION;
const m = new THREE.Mesh(new THREE.BoxGeometry(), new THREE.MeshNormalMaterial()); m.name='Box'; scene.add(m);
function a(){ requestAnimationFrame(a); c.update(); renderer.render(scene,camera);} a();
</script></body></html>
```
