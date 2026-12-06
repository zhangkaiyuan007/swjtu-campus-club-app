/* ==========================================================================
   SWJTU XIPU CAMPUS — REAL-TIME 3D INTERACTIVE GAME DIORAMA (Three.js WebGL)
   Ground plane: Official 2023 SWJTU Xipu Master Plan (calibrated u,v coordinates)
   Hero 3D Cartoon Models:
     1. 犀浦图书馆 (Concave Crescent Arc + Colonnade + Wood Louver Boxes)
     2. 三号教学楼 · 利兹学院 (16F Terracotta Brick Grid Tower + Glass Atrium Podium)
     3. 犀浦飞碟体育馆 (Ribbed Silver UFO Dome + Fan Annex + Stadium Canopy)
     4. 双创中心 (Butterfly Twin-Wing Innovation & Club Hub)
     5. 机车博物园 (Orange-Tile Station + Steam Locomotive w/ Puffing Smoke + Green Diesel)
     6. 犀浦南大门 (3-Arch Red-Brown Stone Classical Tangshan Jiaotong Gate)
   ========================================================================== */

(function () {
  const BOARD_W = 146.3; // Exact 2048 : 1400 aspect ratio
  const BOARD_D = 100.0;

  // Convert calibrated (u%, v%) on official_xipu_plan to 3D world (x, z)
  function uv(uPct, vPct) {
    return {
      x: (uPct / 100 - 0.5) * BOARD_W,
      z: (vPct / 100 - 0.5) * BOARD_D
    };
  }

  let renderer, scene, camera, animId;
  let containerEl = null;
  let labelsLayerEl = null;
  let heroGroups = new Map(); // id -> THREE.Group
  let pickables = [];         // meshes with userData.landmarkId
  let steamPuffs = [];
  let hoveredId = null;
  let selectedId = "all";

  // Smooth orbit / camera target state
  const camState = {
    targetX: 4,
    targetZ: 2,
    goalTargetX: 4,
    goalTargetZ: 2,
    yaw: 0.06,
    goalYaw: 0.06,
    pitch: 0.84,
    goalPitch: 0.84,
    dist: 92,
    goalDist: 92,
    dragging: false,
    panning: false,
    lastX: 0,
    lastY: 0,
    movedPx: 0
  };

  function matToon(hex, opts = {}) {
    return new THREE.MeshStandardMaterial(
      Object.assign(
        {
          color: hex,
          roughness: 0.62,
          metalness: 0.06
        },
        opts
      )
    );
  }

  function enableShadow(obj) {
    obj.traverse((c) => {
      if (c.isMesh) {
        c.castShadow = true;
        c.receiveShadow = true;
      }
    });
    return obj;
  }

  // --------------------------------------------------------------------------
  // 1. 犀浦图书馆 (Crescent Arc hugging north bay of Xi Lake at u=39.8, v=46.2)
  // --------------------------------------------------------------------------
  function buildLibraryModel() {
    const g = new THREE.Group();
    const whiteMat = matToon(0xf7f6f2);
    const glassMat = matToon(0x6da8d6, { roughness: 0.18, metalness: 0.35 });
    const woodMat = matToon(0xc88a4b);
    const roofMat = matToon(0xe5e7eb);
    const deckMat = matToon(0xd6d3cb);

    // Waterside semicircular terrace stepping into Xi Lake (+z)
    const deck = new THREE.Mesh(new THREE.CylinderGeometry(4.2, 4.6, 0.45, 28), deckMat);
    deck.position.set(0, 0.22, 3.2);
    g.add(deck);

    // Concave crescent body built from curved segments (opening faces +z toward Xi Lake!)
    const R = 9.2;
    const centerZ = 8.2; // Arc center in Xi Lake so building bows around the bay
    const segs = 14;
    const startAng = Math.PI + 0.46; // ~206 deg to ~334 deg (centered at -z from lake center)
    const endAng = Math.PI * 2 - 0.46;

    for (let i = 0; i < segs; i++) {
      const t = (i + 0.5) / segs;
      const ang = startAng + (endAng - startAng) * t;
      const cx = Math.cos(ang) * R;
      const cz = centerZ + Math.sin(ang) * R;

      // Glass core block
      const segGlass = new THREE.Mesh(new THREE.BoxGeometry(1.55, 4.4, 2.8), glassMat);
      segGlass.position.set(cx, 2.3, cz);
      segGlass.rotation.y = -ang + Math.PI / 2;
      g.add(segGlass);

      // Floor slabs (5 floors)
      for (let f = 0; f < 5; f++) {
        const slab = new THREE.Mesh(new THREE.BoxGeometry(1.62, 0.16, 3.05), whiteMat);
        slab.position.set(cx, 0.5 + f * 0.92, cz);
        slab.rotation.y = -ang + Math.PI / 2;
        g.add(slab);
      }

      // Signature honey-wood sunshade louver boxes on alternating bays (from real photo!)
      if (i % 2 === 1) {
        const louver = new THREE.Mesh(new THREE.BoxGeometry(1.1, 1.45, 0.38), woodMat);
        const lx = Math.cos(ang) * (R - 1.48);
        const lz = centerZ + Math.sin(ang) * (R - 1.48);
        louver.position.set(lx, 2.8, lz);
        louver.rotation.y = -ang + Math.PI / 2;
        g.add(louver);
      }

      // Tall slender white colonnade pillar along lakeside facade
      const col = new THREE.Mesh(new THREE.CylinderGeometry(0.13, 0.13, 4.7, 10), whiteMat);
      const px = Math.cos(ang) * (R - 1.62);
      const pz = centerZ + Math.sin(ang) * (R - 1.62);
      col.position.set(px, 2.35, pz);
      g.add(col);

      // Overhanging flat cornice roof
      const roof = new THREE.Mesh(new THREE.BoxGeometry(1.72, 0.32, 3.55), roofMat);
      roof.position.set(cx, 4.72, cz);
      roof.rotation.y = -ang + Math.PI / 2;
      g.add(roof);
    }

    return enableShadow(g);
  }

  // --------------------------------------------------------------------------
  // 2. 三号教学楼 · 利兹学院 (16F Red-Brown Brick Grid Tower + 5F Glass Atrium Courtyard)
  // --------------------------------------------------------------------------
  function buildX3LeedsModel() {
    const g = new THREE.Group();
    const brickMat = matToon(0x9e4b33); // Authentic SWJTU X3 reddish-brown terracotta brick
    const darkWinMat = matToon(0x2a3b4c, { roughness: 0.25, metalness: 0.3 });
    const glassAtriumMat = matToon(0x8ec5e8, { roughness: 0.15, metalness: 0.4, transparent: true, opacity: 0.88 });
    const roofMat = matToon(0xd6d3cd);

    // 5-story courtyard podium wings
    const wingW = new THREE.Mesh(new THREE.BoxGeometry(2.1, 3.2, 8.6), brickMat);
    wingW.position.set(-2.6, 1.6, 0);
    g.add(wingW);

    const wingE = new THREE.Mesh(new THREE.BoxGeometry(2.1, 3.2, 8.6), brickMat);
    wingE.position.set(2.6, 1.6, 0);
    g.add(wingE);

    const wingN = new THREE.Mesh(new THREE.BoxGeometry(3.4, 3.2, 2.0), brickMat);
    wingN.position.set(0, 1.6, -3.3);
    g.add(wingN);

    // Transparent glass atrium connecting front (south-west face in leeds_bldg_zoom.jpg!)
    const atrium = new THREE.Mesh(new THREE.BoxGeometry(3.3, 2.8, 2.2), glassAtriumMat);
    atrium.position.set(0, 1.4, 2.8);
    g.add(atrium);

    // Iconic 16-story Terracotta Brick High-Rise Tower rising at front-left corner
    const towerH = 9.4;
    const towerCore = new THREE.Mesh(new THREE.BoxGeometry(3.1, towerH, 3.1), darkWinMat);
    towerCore.position.set(-2.35, towerH / 2, 2.65);
    g.add(towerCore);

    // Terracotta brick grid mullions on the 16-story tower
    for (let i = -2; i <= 2; i++) {
      const vBar1 = new THREE.Mesh(new THREE.BoxGeometry(0.18, towerH, 3.22), brickMat);
      vBar1.position.set(-2.35 + i * 0.68, towerH / 2, 2.65);
      g.add(vBar1);

      const vBar2 = new THREE.Mesh(new THREE.BoxGeometry(3.22, towerH, 0.18), brickMat);
      vBar2.position.set(-2.35, towerH / 2, 2.65 + i * 0.68);
      g.add(vBar2);
    }
    for (let f = 1; f <= 9; f++) {
      const hBand = new THREE.Mesh(new THREE.BoxGeometry(3.24, 0.22, 3.24), brickMat);
      hBand.position.set(-2.35, f * 1.0, 2.65);
      g.add(hBand);
    }
    const towerCap = new THREE.Mesh(new THREE.BoxGeometry(3.3, 0.42, 3.3), brickMat);
    towerCap.position.set(-2.35, towerH + 0.15, 2.65);
    g.add(towerCap);

    const roofTop = new THREE.Mesh(new THREE.BoxGeometry(2.8, 0.15, 2.8), roofMat);
    roofTop.position.set(-2.35, towerH + 0.38, 2.65);
    g.add(roofTop);

    return enableShadow(g);
  }

  // --------------------------------------------------------------------------
  // 3. 犀浦飞碟体育馆 + 扇形副馆 (Ribbed Silver-Slate UFO Saucer Dome)
  // --------------------------------------------------------------------------
  function buildFlyingSaucerGymModel() {
    const g = new THREE.Group();
    const domeMat = matToon(0xd8dde6, { roughness: 0.32, metalness: 0.42 });
    const ribMat = matToon(0x9aa5b4, { roughness: 0.35, metalness: 0.5 });
    const glassDrumMat = matToon(0xf6c97a, { roughness: 0.25, emissive: 0xd97706, emissiveIntensity: 0.22 });
    const whiteMat = matToon(0xf4f4f6);

    // Circular podium plaza
    const plinth = new THREE.Mesh(new THREE.CylinderGeometry(5.6, 6.0, 0.45, 32), matToon(0xe2dfd7));
    plinth.position.y = 0.22;
    g.add(plinth);

    // Warm-lit glass curtain wall drum
    const drum = new THREE.Mesh(new THREE.CylinderGeometry(4.6, 4.3, 1.65, 32), glassDrumMat);
    drum.position.y = 1.15;
    g.add(drum);

    // White ring beam
    const ring = new THREE.Mesh(new THREE.TorusGeometry(5.15, 0.24, 12, 40), whiteMat);
    ring.rotation.x = Math.PI / 2;
    ring.position.y = 1.95;
    g.add(ring);

    // Shallow wide UFO Saucer Dome
    const dome = new THREE.Mesh(new THREE.SphereGeometry(5.2, 36, 18, 0, Math.PI * 2, 0, Math.PI * 0.44), domeMat);
    dome.scale.set(1, 0.36, 1);
    dome.position.y = 1.72;
    g.add(dome);

    // Top cupola cap + radial ribs
    const cap = new THREE.Mesh(new THREE.CylinderGeometry(1.3, 1.7, 0.35, 24), whiteMat);
    cap.position.y = 3.55;
    g.add(cap);

    for (let i = 0; i < 12; i++) {
      const rib = new THREE.Mesh(new THREE.BoxGeometry(0.14, 0.18, 5.1), ribMat);
      const a = (i / 12) * Math.PI * 2;
      rib.position.set(Math.cos(a) * 2.5, 2.72, Math.sin(a) * 2.5);
      rib.rotation.y = -a + Math.PI / 2;
      rib.rotation.x = 0.28;
      g.add(rib);
    }

    // Stepped fan-shaped natatorium annex on right (+x, +z per official master plan!)
    for (let k = 0; k < 3; k++) {
      const annex = new THREE.Mesh(new THREE.BoxGeometry(3.4, 1.45, 2.1), whiteMat);
      const ang = -0.35 + k * 0.42;
      annex.position.set(5.8 + Math.cos(ang) * 1.4, 0.9, 1.8 + k * 2.2);
      annex.rotation.y = -ang * 0.6;
      g.add(annex);
    }

    return enableShadow(g);
  }

  // --------------------------------------------------------------------------
  // 4. 双创中心 (Butterfly / V-Wing White & Glass Innovation Hub)
  // --------------------------------------------------------------------------
  function buildInnovationModel() {
    const g = new THREE.Group();
    const whiteMat = matToon(0xf8f9fa);
    const glassMat = matToon(0x60a5fa, { roughness: 0.2, metalness: 0.35 });
    const greenRoof = matToon(0x74b868);

    const wingL = new THREE.Mesh(new THREE.BoxGeometry(2.6, 2.9, 7.8), whiteMat);
    wingL.position.set(-2.1, 1.45, 0.3);
    wingL.rotation.y = 0.32;
    g.add(wingL);

    const wingR = new THREE.Mesh(new THREE.BoxGeometry(2.6, 2.9, 7.8), whiteMat);
    wingR.position.set(2.1, 1.45, -0.3);
    wingR.rotation.y = -0.36;
    g.add(wingR);

    const bridge = new THREE.Mesh(new THREE.BoxGeometry(4.2, 2.2, 2.6), glassMat);
    bridge.position.set(0, 1.6, 0);
    g.add(bridge);

    const terraceL = new THREE.Mesh(new THREE.BoxGeometry(2.0, 0.16, 6.6), greenRoof);
    terraceL.position.set(-2.1, 2.98, 0.3);
    terraceL.rotation.y = 0.32;
    g.add(terraceL);

    return enableShadow(g);
  }

  // --------------------------------------------------------------------------
  // 5. 机车博物园 (Orange-Tile Station + Black Steam Locomotive + Green Diesel)
  // --------------------------------------------------------------------------
  function buildLocomotiveParkModel() {
    const g = new THREE.Group();
    const creamWall = matToon(0xf4ead5);
    const orangeRoof = matToon(0xd96538);
    const brickPlaza = matToon(0xc86d58);
    const ironBlack = matToon(0x22252a, { roughness: 0.4, metalness: 0.45 });
    const wheelRed = matToon(0xc92a2a);
    const dfGreen = matToon(0x2f6b48);
    const dfStripe = matToon(0xeab308);
    const railMat = matToon(0x64748b, { metalness: 0.6 });

    // Red-brick heritage plaza
    const plaza = new THREE.Mesh(new THREE.BoxGeometry(10.5, 0.25, 5.6), brickPlaza);
    plaza.position.y = 0.12;
    g.add(plaza);

    // Vintage cream station house with terracotta-orange hipped roof (from loco_news_0.jpg!)
    const hall = new THREE.Mesh(new THREE.BoxGeometry(4.2, 1.8, 2.4), creamWall);
    hall.position.set(-2.2, 1.0, -1.1);
    g.add(hall);

    const roof = new THREE.Mesh(new THREE.ConeGeometry(3.1, 1.25, 4), orangeRoof);
    roof.rotation.y = Math.PI / 4;
    roof.scale.set(1.15, 1, 0.72);
    roof.position.set(-2.2, 2.5, -1.1);
    g.add(roof);

    // Two parallel railway tracks along X
    for (const tz of [0.85, 2.05]) {
      const r1 = new THREE.Mesh(new THREE.BoxGeometry(10.2, 0.1, 0.1), railMat);
      r1.position.set(0, 0.3, tz - 0.28);
      g.add(r1);
      const r2 = new THREE.Mesh(new THREE.BoxGeometry(10.2, 0.1, 0.1), railMat);
      r2.position.set(0, 0.3, tz + 0.28);
      g.add(r2);
    }

    // Classic Black & Red Jianshe Steam Locomotive (#8328)
    const steamGroup = new THREE.Group();
    steamGroup.position.set(1.5, 0.35, 2.05);
    const chassis = new THREE.Mesh(new THREE.BoxGeometry(4.0, 0.32, 0.86), wheelRed);
    chassis.position.y = 0.32;
    steamGroup.add(chassis);

    const boiler = new THREE.Mesh(new THREE.CylinderGeometry(0.42, 0.42, 2.7, 16), ironBlack);
    boiler.rotation.z = Math.PI / 2;
    boiler.position.set(0.45, 0.85, 0);
    steamGroup.add(boiler);

    const cab = new THREE.Mesh(new THREE.BoxGeometry(1.1, 1.15, 0.92), ironBlack);
    cab.position.set(-1.3, 0.95, 0);
    steamGroup.add(cab);

    const stack = new THREE.Mesh(new THREE.CylinderGeometry(0.14, 0.11, 0.55, 12), ironBlack);
    stack.position.set(1.45, 1.35, 0);
    steamGroup.add(stack);

    for (let wx = -1.2; wx <= 1.2; wx += 0.8) {
      for (const wz of [-0.46, 0.46]) {
        const wh = new THREE.Mesh(new THREE.CylinderGeometry(0.26, 0.26, 0.08, 14), wheelRed);
        wh.rotation.x = Math.PI / 2;
        wh.position.set(wx, 0.26, wz);
        steamGroup.add(wh);
      }
    }
    g.add(steamGroup);

    // Animated white steam puffs rising from smokestack!
    steamPuffs = [];
    const puffMat = matToon(0xffffff, { transparent: true, opacity: 0.82 });
    for (let p = 0; p < 3; p++) {
      const puff = new THREE.Mesh(new THREE.SphereGeometry(0.22 + p * 0.06, 10, 10), puffMat.clone());
      puff.userData.phase = p * 0.33;
      steamGroup.add(puff);
      steamPuffs.push(puff);
    }

    // Retro Green Dongfeng-4 Diesel Locomotive on inner track!
    const df = new THREE.Mesh(new THREE.BoxGeometry(3.6, 1.05, 0.88), dfGreen);
    df.position.set(-1.4, 0.88, 0.85);
    g.add(df);
    const stripe = new THREE.Mesh(new THREE.BoxGeometry(3.64, 0.16, 0.91), dfStripe);
    stripe.position.set(-1.4, 0.72, 0.85);
    g.add(stripe);

    return enableShadow(g);
  }

  // --------------------------------------------------------------------------
  // 6. 犀浦南大门 (Red-Brown Granite 3-Arch Classical Tangshan Jiaotong Gate)
  // --------------------------------------------------------------------------
  function buildSouthGateModel() {
    const g = new THREE.Group();
    const stoneMat = matToon(0x9e715b); // Authentic warm reddish-brown granite from south_gate_arch.jpg
    const trimMat = matToon(0x845c48);
    const plaqueMat = matToon(0xfaf8f5);

    // Gate faces Xi'an Road on the right (+x), so align gate width along Z!
    const inner = new THREE.Group();
    inner.rotation.y = Math.PI / 2;

    // 4 main stone piers forming 1 wide central arch + 2 side pedestrian arches
    const pierPositions = [-3.4, -1.45, 1.45, 3.4];
    pierPositions.forEach((px, idx) => {
      const w = idx === 1 || idx === 2 ? 0.95 : 0.82;
      const h = idx === 1 || idx === 2 ? 3.8 : 2.9;
      const pier = new THREE.Mesh(new THREE.BoxGeometry(w, h, 1.05), stoneMat);
      pier.position.set(px, h / 2, 0);
      inner.add(pier);

      // Classical engaged twin columns on front & back
      for (const cz of [-0.54, 0.54]) {
        const col = new THREE.Mesh(new THREE.CylinderGeometry(0.11, 0.12, h - 0.3, 10), trimMat);
        col.position.set(px, h / 2, cz);
        inner.add(col);
      }
    });

    // Central upper entablature & arch lintel
    const lintelCenter = new THREE.Mesh(new THREE.BoxGeometry(3.9, 1.15, 1.08), stoneMat);
    lintelCenter.position.set(0, 3.65, 0);
    inner.add(lintelCenter);

    // Side lintels over pedestrian arches
    for (const sx of [-2.42, 2.42]) {
      const sideLintel = new THREE.Mesh(new THREE.BoxGeometry(1.95, 0.72, 0.98), stoneMat);
      sideLintel.position.set(sx, 2.68, 0);
      inner.add(sideLintel);
    }

    // Top stepped cornice & attic parapet (exact silhouette of south_gate_arch.jpg!)
    const cornice = new THREE.Mesh(new THREE.BoxGeometry(4.35, 0.26, 1.28), trimMat);
    cornice.position.set(0, 4.32, 0);
    inner.add(cornice);

    const attic = new THREE.Mesh(new THREE.BoxGeometry(2.8, 0.48, 0.92), stoneMat);
    attic.position.set(0, 4.65, 0);
    inner.add(attic);

    // Signature white marble plaque ("交通大学" / "唐山路礦學堂") on both faces
    for (const pz of [-0.56, 0.56]) {
      const plaque = new THREE.Mesh(new THREE.BoxGeometry(2.05, 0.48, 0.06), plaqueMat);
      plaque.position.set(0, 3.72, pz);
      inner.add(plaque);
    }

    g.add(inner);
    return enableShadow(g);
  }

  // --------------------------------------------------------------------------
  // SURROUNDING REAL CAMPUS CONTEXT BLOCKS (1-9# Teaching, Zonghe, Stadium, Dorms)
  // --------------------------------------------------------------------------
  function buildCampusContext(scene) {
    const creamBldg = matToon(0xefede7);
    const roofGrey = matToon(0xd8d5cc);
    const brick7 = matToon(0xb05a41);
    const dormWall = matToon(0xf3f1eb);
    const stadiumCanopy = matToon(0xffffff);
    const treeMat = matToon(0x558b46);
    const ginkgoMat = matToon(0xe0a82e);

    function addCourtyardBlock(u, v, w, d, h, mat = creamBldg, rotY = 0) {
      const p = uv(u, v);
      const grp = new THREE.Group();
      grp.position.set(p.x, 0, p.z);
      grp.rotation.y = rotY;
      const t = 1.35;
      const n = new THREE.Mesh(new THREE.BoxGeometry(w, h, t), mat);
      n.position.set(0, h / 2, -d / 2 + t / 2);
      const s = new THREE.Mesh(new THREE.BoxGeometry(w, h, t), mat);
      s.position.set(0, h / 2, d / 2 - t / 2);
      const e = new THREE.Mesh(new THREE.BoxGeometry(t, h, d - t * 2), mat);
      e.position.set(w / 2 - t / 2, h / 2, 0);
      const west = new THREE.Mesh(new THREE.BoxGeometry(t, h, d - t * 2), mat);
      west.position.set(-w / 2 + t / 2, h / 2, 0);
      grp.add(n, s, e, west);
      enableShadow(grp);
      scene.add(grp);
    }

    // 综合楼 (Admin Tower north of Library on central axis)
    addCourtyardBlock(37.2, 20.8, 6.2, 7.2, 5.2, creamBldg, 0.1);
    // Teaching Buildings 2#, 4#, 5#, 6#, 7# (red brick!), 8#, 9#
    addCourtyardBlock(61.8, 43.2, 6.8, 9.6, 3.1, creamBldg, -0.05); // 2号教学楼
    addCourtyardBlock(50.2, 26.5, 7.2, 10.5, 3.2, creamBldg, 0.08); // 4号教学楼
    addCourtyardBlock(60.2, 25.8, 6.6, 9.4, 3.1, creamBldg, -0.04); // 5号教学楼
    addCourtyardBlock(68.8, 25.5, 6.4, 7.0, 3.0, creamBldg, -0.04); // 6号教学楼
    addCourtyardBlock(76.8, 26.5, 4.8, 4.8, 3.3, brick7, 0);        // 7号教学楼 (red brick per loco_news_2!)
    addCourtyardBlock(24.8, 49.0, 7.6, 6.8, 3.0, creamBldg, -0.15); // 8号教学楼
    addCourtyardBlock(31.8, 32.5, 5.8, 7.8, 3.1, creamBldg, 0.14);  // 9号教学楼

    // 1号教学楼 distinctive "A"-shaped twin converging wings (u=70.5, v=42.2)
    const p1 = uv(70.5, 42.2);
    const b1 = new THREE.Group();
    b1.position.set(p1.x, 0, p1.z);
    const w1L = new THREE.Mesh(new THREE.BoxGeometry(1.7, 3.1, 10.2), creamBldg);
    w1L.position.set(-1.6, 1.55, 0);
    w1L.rotation.y = -0.14;
    const w1R = new THREE.Mesh(new THREE.BoxGeometry(1.7, 3.1, 10.2), creamBldg);
    w1R.position.set(1.6, 1.55, 0);
    w1R.rotation.y = 0.14;
    const w1Bar = new THREE.Mesh(new THREE.BoxGeometry(3.6, 2.8, 1.6), creamBldg);
    w1Bar.position.set(0, 1.4, 1.2);
    b1.add(w1L, w1R, w1Bar);
    scene.add(enableShadow(b1));

    // 主体育场 (Main Stadium white crescent grandstand roof at u=36.5, v=82.2)
    const stPos = uv(37.2, 78.2);
    const stGroup = new THREE.Group();
    stGroup.position.set(stPos.x, 0, stPos.z);
    for (let i = 0; i < 9; i++) {
      const ang = 0.35 + (i / 8) * 2.15;
      const stand = new THREE.Mesh(new THREE.BoxGeometry(2.3, 1.7, 1.8), stadiumCanopy);
      stand.position.set(Math.cos(ang) * 7.8, 1.15, Math.sin(ang) * 5.2);
      stand.rotation.y = -ang + Math.PI / 2;
      stand.rotation.x = -0.25;
      stGroup.add(stand);
    }
    scene.add(enableShadow(stGroup));

    // 天佑斋 (Tianyouzhai Student Dormitory slabs along West & South-Central)
    const dormCoords = [
      [7.5, 74], [11.5, 74], [15.5, 74], [20.5, 74],
      [56.5, 75], [62.5, 75], [70.5, 75], [76.5, 75],
      [56.5, 82], [62.5, 82], [70.5, 82], [76.5, 82]
    ];
    dormCoords.forEach(([du, dv]) => {
      const dp = uv(du, dv);
      const dm = new THREE.Mesh(new THREE.BoxGeometry(3.2, 2.4, 5.2), dormWall);
      dm.position.set(dp.x, 1.2, dp.z);
      dm.castShadow = true;
      dm.receiveShadow = true;
      const cap = new THREE.Mesh(new THREE.BoxGeometry(3.3, 0.2, 5.3), roofGrey);
      cap.position.set(dp.x, 2.5, dp.z);
      scene.add(dm, cap);
    });

    // Stylized miniature campus trees & golden ginkgos along avenues and Xi Lake
    const treeSpots = [
      [35, 42, true], [44, 41, true], [41, 34, true], [38, 29, true],
      [48, 57, false], [55, 57, false], [33, 58, false], [20, 44, false],
      [17, 56, false], [82, 23, true], [89, 24, true], [88, 36, false],
      [66, 36, true], [56, 36, true], [46, 37, true]
    ];
    treeSpots.forEach(([tu, tv, isGold]) => {
      const tp = uv(tu, tv);
      const trunk = new THREE.Mesh(new THREE.CylinderGeometry(0.14, 0.18, 0.8, 6), matToon(0x6b4f3a));
      trunk.position.set(tp.x, 0.4, tp.z);
      const crown = new THREE.Mesh(
        new THREE.SphereGeometry(0.85, 10, 10),
        isGold ? ginkgoMat : treeMat
      );
      crown.position.set(tp.x, 1.35, tp.z);
      crown.scale.set(1, 1.18, 1);
      crown.castShadow = true;
      scene.add(trunk, crown);
    });
  }

  // --------------------------------------------------------------------------
  // MOUNT & RENDER LOOP
  // --------------------------------------------------------------------------
  window.Campus3D = {
    mount(hostEl, landmarks, activeZoneId, eventCounts, lang, onSelectZone) {
      selectedId = activeZoneId || "all";
      if (!window.THREE || !hostEl) return;

      // Always re-attach cleanly when DOM re-renders
      if (!renderer) {
        initScene();
      }

      containerEl = hostEl.querySelector(".webgl-canvas-host");
      labelsLayerEl = hostEl.querySelector(".webgl-labels-host");
      if (!containerEl || !labelsLayerEl) return;

      containerEl.innerHTML = "";
      containerEl.appendChild(renderer.domElement);
      resizeRenderer();

      // Build floating HTML game pins synced to 3D roof anchors
      labelsLayerEl.innerHTML = landmarks
        .map((lm) => {
          const cnt = eventCounts[lm.id] || 0;
          const label = lang === "zh" ? lm.nameZh : lm.nameEn;
          const isSel = selectedId === lm.id;
          return `
            <button
              type="button"
              class="map3d-pin ${isSel ? "selected" : ""}"
              data-lmid="${lm.id}"
            >
              <span>${label}</span>
              ${cnt > 0 ? `<span class="map3d-pin-badge">${cnt}</span>` : ""}
            </button>
          `;
        })
        .join("");

      labelsLayerEl.querySelectorAll(".map3d-pin").forEach((btn) => {
        btn.addEventListener("click", (ev) => {
          ev.stopPropagation();
          const id = btn.getAttribute("data-lmid");
          focusBuilding(id);
          onSelectZone(id);
        });
      });

      // Focus camera smoothly if a landmark is selected (widen overview on narrow mobile screens)
      const defaultDist = (containerEl.clientWidth || 800) < 440 ? 104 : 88;
      if (selectedId !== "all" && heroGroups.has(selectedId)) {
        const grp = heroGroups.get(selectedId);
        camState.goalTargetX = grp.position.x;
        camState.goalTargetZ = grp.position.z + 2;
        camState.goalDist = 54;
        camState.goalPitch = 0.72;
      } else {
        camState.goalTargetX = 6;
        camState.goalTargetZ = 2;
        camState.goalDist = defaultDist;
        camState.dist = defaultDist;
        camState.goalPitch = 0.84;
      }

      bindPointerControls(renderer.domElement, onSelectZone);
    },

    previewZone(zoneId) {
      hoveredId = zoneId || null;
      if (selectedId !== "all") return;
      if (zoneId && heroGroups.has(zoneId)) {
        const grp = heroGroups.get(zoneId);
        camState.goalTargetX = grp.position.x * 0.55;
        camState.goalTargetZ = grp.position.z * 0.55 + 2;
        camState.goalDist = 74;
      } else {
        camState.goalTargetX = 4;
        camState.goalTargetZ = 2;
        camState.goalDist = 88;
      }
    },

    resetView(onSelectZone) {
      camState.goalTargetX = 4;
      camState.goalTargetZ = 2;
      camState.goalYaw = 0.06;
      camState.goalPitch = 0.84;
      camState.goalDist = 92;
      if (selectedId !== "all" && onSelectZone) onSelectZone("all");
    },

    zoom(delta) {
      camState.goalDist = Math.max(36, Math.min(128, camState.goalDist + delta));
    }
  };

  function focusBuilding(id) {
    if (id && id !== "all" && heroGroups.has(id)) {
      const grp = heroGroups.get(id);
      camState.goalTargetX = grp.position.x;
      camState.goalTargetZ = grp.position.z + 2;
      camState.goalDist = 50;
    }
  }

  function initScene() {
    scene = new THREE.Scene();
    scene.background = new THREE.Color(0xdce6d5);
    scene.fog = new THREE.Fog(0xdce6d5, 135, 235);

    camera = new THREE.PerspectiveCamera(36, 16 / 8, 1, 350);

    renderer = new THREE.WebGLRenderer({ antialias: true, powerPreference: "high-performance" });
    renderer.setPixelRatio(Math.min(window.devicePixelRatio || 1, 2));
    renderer.shadowMap.enabled = true;
    renderer.shadowMap.type = THREE.PCFSoftShadowMap;
    renderer.outputColorSpace = THREE.SRGBColorSpace;

    // Warm sunlit game lighting
    const hemi = new THREE.HemisphereLight(0xfffcf2, 0x6f8f5e, 1.08);
    scene.add(hemi);

    const sun = new THREE.DirectionalLight(0xfff4dc, 1.35);
    sun.position.set(-48, 78, 52);
    sun.castShadow = true;
    sun.shadow.mapSize.width = 2048;
    sun.shadow.mapSize.height = 2048;
    sun.shadow.camera.near = 10;
    sun.shadow.camera.far = 210;
    sun.shadow.camera.left = -85;
    sun.shadow.camera.right = 85;
    sun.shadow.camera.top = 65;
    sun.shadow.camera.bottom = -65;
    sun.shadow.bias = -0.0006;
    scene.add(sun);

    // Outer grass apron + Wooden Diorama Board Plinth
    const plinth = new THREE.Mesh(
      new THREE.BoxGeometry(BOARD_W + 4, 3.2, BOARD_D + 4),
      matToon(0xc8bfae, { roughness: 0.85 })
    );
    plinth.position.y = -1.65;
    scene.add(plinth);

    const texLoader = new THREE.TextureLoader();
    const mapTex = texLoader.load("/assets/map/xipu_gameboard_tex.jpg");
    mapTex.colorSpace = THREE.SRGBColorSpace;
    mapTex.anisotropy = 8;

    const ground = new THREE.Mesh(
      new THREE.PlaneGeometry(BOARD_W, BOARD_D),
      new THREE.MeshStandardMaterial({
        map: mapTex,
        roughness: 0.86,
        metalness: 0.02
      })
    );
    ground.rotation.x = -Math.PI / 2;
    ground.receiveShadow = true;
    scene.add(ground);

    // Build context campus architecture
    buildCampusContext(scene);

    // Build the 6 Interactive Hero SWJTU 3D Models at calibrated (u, v) positions!
    const builders = {
      library: { fn: buildLibraryModel, u: 39.8, v: 46.2, pinY: 6.2 },
      x3: { fn: buildX3LeedsModel, u: 52.8, v: 44.0, pinY: 10.6 },
      saucer: { fn: buildFlyingSaucerGymModel, u: 42.8, v: 67.5, pinY: 5.0 },
      innovation: { fn: buildInnovationModel, u: 30.2, v: 69.5, pinY: 4.5 },
      locomotive: { fn: buildLocomotiveParkModel, u: 85.8, v: 26.8, pinY: 3.6 },
      gate: { fn: buildSouthGateModel, u: 93.2, v: 30.8, pinY: 7.4 }
    };

    heroGroups.clear();
    pickables = [];

    Object.entries(builders).forEach(([id, cfg]) => {
      const pos = uv(cfg.u, cfg.v);
      const wrapper = new THREE.Group();
      wrapper.position.set(pos.x, 0, pos.z);
      wrapper.userData.landmarkId = id;
      wrapper.userData.pinY = cfg.pinY;

      // Glowing selection halo ring on the ground
      const halo = new THREE.Mesh(
        new THREE.RingGeometry(5.6, 6.5, 36),
        new THREE.MeshBasicMaterial({ color: 0x1849a9, side: THREE.DoubleSide, transparent: true, opacity: 0 })
      );
      halo.rotation.x = -Math.PI / 2;
      halo.position.y = 0.08;
      wrapper.add(halo);
      wrapper.userData.halo = halo;

      const model = cfg.fn();
      model.traverse((c) => {
        if (c.isMesh) {
          c.userData.landmarkId = id;
          pickables.push(c);
        }
      });
      wrapper.add(model);
      wrapper.userData.model = model;

      scene.add(wrapper);
      heroGroups.set(id, wrapper);
    });

    window.addEventListener("resize", resizeRenderer);
    animate();
  }

  function resizeRenderer() {
    if (!renderer || !containerEl || !camera) return;
    const w = containerEl.clientWidth || 800;
    const h = containerEl.clientHeight || 420;
    renderer.setSize(w, h, false);
    camera.aspect = w / h;
    camera.updateProjectionMatrix();
  }

  function bindPointerControls(canvas, onSelectZone) {
    if (canvas.__boundControls) {
      canvas.__onSelectZone = onSelectZone;
      return;
    }
    canvas.__boundControls = true;
    canvas.__onSelectZone = onSelectZone;

    const raycaster = new THREE.Raycaster();
    const pointer = new THREE.Vector2();

    function getHitId(ev) {
      const rect = canvas.getBoundingClientRect();
      pointer.x = ((ev.clientX - rect.left) / rect.width) * 2 - 1;
      pointer.y = -((ev.clientY - rect.top) / rect.height) * 2 + 1;
      raycaster.setFromCamera(pointer, camera);
      const hits = raycaster.intersectObjects(pickables, false);
      return hits.length > 0 ? hits[0].object.userData.landmarkId : null;
    }

    canvas.addEventListener("contextmenu", (e) => e.preventDefault());

    canvas.addEventListener("pointerdown", (e) => {
      camState.dragging = true;
      camState.panning = e.button === 2 || e.shiftKey;
      camState.lastX = e.clientX;
      camState.lastY = e.clientY;
      camState.movedPx = 0;
      canvas.setPointerCapture(e.pointerId);
    });

    canvas.addEventListener("pointermove", (e) => {
      if (camState.dragging) {
        const dx = e.clientX - camState.lastX;
        const dy = e.clientY - camState.lastY;
        camState.lastX = e.clientX;
        camState.lastY = e.clientY;
        camState.movedPx += Math.abs(dx) + Math.abs(dy);

        if (camState.panning) {
          const panScale = camState.dist * 0.0014;
          camState.goalTargetX = Math.max(-58, Math.min(58, camState.goalTargetX - dx * panScale));
          camState.goalTargetZ = Math.max(-40, Math.min(40, camState.goalTargetZ - dy * panScale));
        } else {
          camState.goalYaw -= dx * 0.0055;
          camState.goalPitch = Math.max(0.45, Math.min(1.22, camState.goalPitch + dy * 0.0045));
        }
        return;
      }

      const hit = getHitId(e);
      hoveredId = hit;
      canvas.style.cursor = hit ? "pointer" : "grab";
    });

    canvas.addEventListener("pointerup", (e) => {
      camState.dragging = false;
      if (camState.movedPx < 6 && e.button === 0) {
        const hit = getHitId(e);
        if (hit && canvas.__onSelectZone) {
          focusBuilding(hit);
          canvas.__onSelectZone(hit);
        }
      }
    });

    canvas.addEventListener(
      "wheel",
      (e) => {
        e.preventDefault();
        camState.goalDist = Math.max(36, Math.min(128, camState.goalDist + e.deltaY * 0.055));
      },
      { passive: false }
    );
  }

  function animate() {
    animId = requestAnimationFrame(animate);
    if (!renderer || !scene || !camera) return;

    const now = performance.now() * 0.001;

    // Smooth spring damping on camera
    camState.targetX += (camState.goalTargetX - camState.targetX) * 0.1;
    camState.targetZ += (camState.goalTargetZ - camState.targetZ) * 0.1;
    camState.yaw += (camState.goalYaw - camState.yaw) * 0.12;
    camState.pitch += (camState.goalPitch - camState.pitch) * 0.12;
    camState.dist += (camState.goalDist - camState.dist) * 0.12;

    const horiz = Math.cos(camState.pitch) * camState.dist;
    camera.position.set(
      camState.targetX + Math.sin(camState.yaw) * horiz,
      Math.sin(camState.pitch) * camState.dist,
      camState.targetZ + Math.cos(camState.yaw) * horiz
    );
    camera.lookAt(camState.targetX, 0, camState.targetZ);

    // Animate steam locomotive smoke puffs!
    steamPuffs.forEach((puff) => {
      const t = (now * 0.55 + puff.userData.phase) % 1;
      puff.position.set(1.45 - t * 0.5, 1.65 + t * 1.6, Math.sin(now * 2 + t * 4) * 0.1);
      const s = 0.6 + t * 1.15;
      puff.scale.set(s, s, s);
      puff.material.opacity = (1 - t) * 0.72;
    });

    // Hover & selection levitation on the 6 hero 3D models + project screen labels
    const width = containerEl ? containerEl.clientWidth : 0;
    const height = containerEl ? containerEl.clientHeight : 0;

    // Project & de-overlap screen-space pins so zero labels ever collide on narrow mobile screens
    const projectedPins = [];
    heroGroups.forEach((grp, id) => {
      const isSel = selectedId === id;
      const isHov = hoveredId === id;
      const targetY = isSel ? 0.95 + Math.sin(now * 3) * 0.18 : isHov ? 0.65 : 0;
      grp.userData.model.position.y += (targetY - grp.userData.model.position.y) * 0.16;

      const targetHalo = isSel ? 0.85 : isHov ? 0.45 : 0;
      grp.userData.halo.material.opacity += (targetHalo - grp.userData.halo.material.opacity) * 0.18;
      grp.userData.halo.rotation.z = now * 0.5;

      if (labelsLayerEl && width > 0) {
        const pinEl = labelsLayerEl.querySelector(`.map3d-pin[data-lmid="${id}"]`);
        if (pinEl) {
          const v = new THREE.Vector3(
            grp.position.x,
            grp.userData.pinY + grp.userData.model.position.y,
            grp.position.z
          );
          v.project(camera);
          if (v.z < 1) {
            const rawX = (v.x * 0.5 + 0.5) * width;
            const rawY = (-v.y * 0.5 + 0.5) * height;
            const padX = width < 420 ? 44 : 48;
            const sx = Math.max(padX, Math.min(width - padX, rawX));
            const sy = Math.max(26, Math.min(height - 8, rawY));
            projectedPins.push({ pinEl, sx, sy, isHov });
          } else {
            pinEl.style.display = "none";
          }
        }
      }
    });

    for (let pass = 0; pass < 3; pass++) {
      for (let i = 0; i < projectedPins.length; i++) {
        for (let j = i + 1; j < projectedPins.length; j++) {
          const a = projectedPins[i];
          const b = projectedPins[j];
          const minDx = width < 420 ? 78 : 88;
          const minDy = 25;
          if (Math.abs(a.sx - b.sx) < minDx && Math.abs(a.sy - b.sy) < minDy) {
            const push = (minDy - Math.abs(a.sy - b.sy)) * 0.55 + 1;
            if (a.sy <= b.sy) {
              a.sy = Math.max(24, a.sy - push);
              b.sy = Math.min(height - 6, b.sy + push);
            } else {
              b.sy = Math.max(24, b.sy - push);
              a.sy = Math.min(height - 6, a.sy + push);
            }
          }
        }
      }
    }

    projectedPins.forEach(({ pinEl, sx, sy, isHov }) => {
      pinEl.style.transform = `translate(-50%, -100%) translate(${sx.toFixed(1)}px, ${sy.toFixed(1)}px)`;
      pinEl.style.display = "inline-flex";
      pinEl.classList.toggle("hovered", isHov);
    });

    renderer.render(scene, camera);
  }
})();
