```html
<!DOCTYPE html><html><head><script type="importmap">{"imports":{"three":"https://cdn.jsdelivr.net/npm/three@0.160.0/build/three.module.js"}}</script></head><body style="margin:0">
<script type="module">
import * as THREE from 'three';
const scene = new THREE.Scene(); scene.background = new THREE.Color(0x203040);
const camera = new THREE.PerspectiveCamera(60, innerWidth / innerHeight, 0.1, 100); camera.position.set(0, 1.5, 5);
const renderer = new THREE.WebGLRenderer(); renderer.setSize(innerWidth, innerHeight); document.body.appendChild(renderer.domElement);
scene.add(new THREE.AmbientLight(0xffffff, 0.7));
const sun = new THREE.DirectionalLight(0xffffff, 1); sun.position.set(3, 5, 4); scene.add(sun);
// Bug on purpose: 4 vertices but the indices reference vertex 4.
const leaf = new THREE.BufferGeometry();
leaf.setAttribute('position', new THREE.Float32BufferAttribute([-0.1, 0, 0, 0.1, 0, 0, 0, 0.9, 0, 0, 0.4, 0.09], 3));
leaf.setIndex([0, 1, 2, 2, 4, 3, 3, 4, 1]);
leaf.computeVertexNormals();
const leafMesh = new THREE.Mesh(leaf, new THREE.MeshLambertMaterial({ color: 0x40c050, side: THREE.DoubleSide })); leafMesh.name = 'Leaf'; leafMesh.position.set(-1.5, 0, 0); scene.add(leafMesh);
const box = new THREE.Mesh(new THREE.BoxGeometry(1.5, 1.5, 1.5), new THREE.MeshLambertMaterial({ color: 0xe0562f })); box.name = 'Box'; scene.add(box);
let renders = 0;
function a(t) { requestAnimationFrame(a); box.rotation.y = t / 800; renderer.render(scene, camera); window.__adtRenders = ++renders; }
requestAnimationFrame(a);
</script></body></html>
```
