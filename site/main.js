(() => {
  "use strict";

  const reduced = window.matchMedia("(prefers-reduced-motion: reduce)").matches;

  /* ---------------------------------------------------------------
     1. Under-the-desk canvas: lamp-light circle follows pointer,
        and the shy ghost peeks out from the desk edge.
     --------------------------------------------------------------- */
  const hero = document.getElementById("hero");
  const canvas = document.getElementById("underdesk");
  if (hero && canvas) {
    const ctx = canvas.getContext("2d");
    const dpr = Math.min(window.devicePixelRatio || 1, 2);
    let w = 0;
    let h = 0;
    let raf = 0;
    let visible = true;
    let hasPointer = false;
    const pointer = { x: 0, y: 0, tx: 0, ty: 0 };

    // Subtle floating dust motes under the desk
    const motes = Array.from({ length: 26 }, (_, i) => ({
      x: ((i * 197.3) % 100) / 100,
      y: ((i * 73.1 + 19) % 100) / 100,
      r: 0.9 + (i % 3) * 0.55,
      vx: (i % 2 === 0 ? 1 : -1) * (0.000018 + (i % 5) * 0.000006),
      vy: -0.000014 - (i % 4) * 0.000005,
      a: 0.14 + (i % 4) * 0.05,
    }));

    // Shy ghost state: peeks near the bottom-left / under-desk rim
    const ghost = {
      anchorX: 0.44,
      targetAnchorX: 0.44,
      peek: 0.55,        // 0 = tucked away, 1 = peeking out
      targetPeek: 0.6,
      shyTimer: 0,
      blink: 0,
    };

    function resize() {
      const rect = hero.getBoundingClientRect();
      w = Math.max(1, Math.floor(rect.width));
      h = Math.max(1, Math.floor(rect.height));
      canvas.width = Math.floor(w * dpr);
      canvas.height = Math.floor(h * dpr);
      ctx.setTransform(dpr, 0, 0, dpr, 0, 0);
      if (!hasPointer) {
        pointer.x = pointer.tx = w * 0.42;
        pointer.y = pointer.ty = h * 0.62;
      }
      if (reduced) draw(0);
    }

    function drawGhost(gx, gy, scale, lookX, lookY, alpha) {
      if (alpha <= 0.01) return;
      ctx.save();
      ctx.translate(gx, gy);
      ctx.scale(scale, scale);
      ctx.globalAlpha = alpha;

      // Exact Deskgeist ghost silhouette centered around (0, 0)
      ctx.translate(-50, -52);
      ctx.beginPath();
      ctx.moveTo(50, 12);
      ctx.bezierCurveTo(32, 12, 20, 25, 20, 43);
      ctx.lineTo(20, 79);
      ctx.bezierCurveTo(20, 86, 27, 88, 31, 83);
      ctx.bezierCurveTo(35, 78, 40, 79, 43, 84);
      ctx.bezierCurveTo(47, 90, 54, 90, 58, 84);
      ctx.bezierCurveTo(61, 79.5, 65, 79, 69, 82.5);
      ctx.bezierCurveTo(75, 88, 86, 88, 91, 79);
      ctx.bezierCurveTo(92.5, 76, 89.5, 74.5, 87, 76);
      ctx.bezierCurveTo(83, 78, 80, 75, 80, 69);
      ctx.lineTo(80, 43);
      ctx.bezierCurveTo(80, 25, 68, 12, 50, 12);
      ctx.closePath();
      ctx.fillStyle = "#F1E9D6";
      ctx.fill();

      // Eyes follow the lamp-light pointer subtly
      const ex = Math.max(-5, Math.min(5, lookX * 5));
      const ey = Math.max(-4, Math.min(4, lookY * 4));
      const eyeRy = ghost.blink > 0.5 ? 1.2 : 7.4;
      ctx.fillStyle = "#0B0E0C";
      ctx.beginPath();
      ctx.ellipse(40 + ex, 43 + ey, 5.2, eyeRy, 0, 0, Math.PI * 2);
      ctx.ellipse(60 + ex, 43 + ey, 5.2, eyeRy, 0, 0, Math.PI * 2);
      ctx.fill();
      ctx.restore();
    }

    function draw(now) {
      ctx.clearRect(0, 0, w, h);

      // Subtle architectural under-desk grid lines (very quiet)
      ctx.strokeStyle = "rgba(124, 227, 139, 0.035)";
      ctx.lineWidth = 1;
      const step = 64;
      for (let x = (w % step) * 0.5; x < w; x += step) {
        ctx.beginPath();
        ctx.moveTo(x, 0);
        ctx.lineTo(x, h);
        ctx.stroke();
      }
      for (let y = (h % step) * 0.5; y < h; y += step) {
        ctx.beginPath();
        ctx.moveTo(0, y);
        ctx.lineTo(w, y);
        ctx.stroke();
      }

      // Desk lip shadow across the top edge of the hero
      const topGrad = ctx.createLinearGradient(0, 0, 0, 110);
      topGrad.addColorStop(0, "rgba(0, 0, 0, 0.45)");
      topGrad.addColorStop(1, "rgba(0, 0, 0, 0)");
      ctx.fillStyle = topGrad;
      ctx.fillRect(0, 0, w, 110);

      // Idle drift when no pointer has moved yet
      if (!hasPointer && !reduced) {
        pointer.tx = w * (0.44 + Math.sin(now * 0.00045) * 0.14);
        pointer.ty = h * (0.58 + Math.cos(now * 0.00033) * 0.12);
      }

      pointer.x += (pointer.tx - pointer.x) * (reduced ? 1 : 0.085);
      pointer.y += (pointer.ty - pointer.y) * (reduced ? 1 : 0.085);

      // Warm bone desk-lamp circle with faint green scatter
      const radius = Math.max(240, Math.min(420, w * 0.34));
      const lamp = ctx.createRadialGradient(pointer.x, pointer.y, 0, pointer.x, pointer.y, radius);
      lamp.addColorStop(0, "rgba(241, 233, 214, 0.135)");
      lamp.addColorStop(0.36, "rgba(124, 227, 139, 0.068)");
      lamp.addColorStop(0.72, "rgba(124, 227, 139, 0.018)");
      lamp.addColorStop(1, "rgba(11, 14, 12, 0)");
      ctx.fillStyle = lamp;
      ctx.fillRect(0, 0, w, h);

      // Shy ghost peeking from the bottom edge under the desk
      const gx = w * ghost.anchorX;
      const baseBottom = h + 16;
      const peekHeight = 56;
      const gy = baseBottom - ghost.peek * peekHeight;
      const dx = pointer.x - gx;
      const dy = pointer.y - gy;
      const dist = Math.hypot(dx, dy);

      if (!reduced) {
        if (ghost.shyTimer > 0) {
          ghost.shyTimer -= 1;
          ghost.targetPeek = 0.08;
          if (ghost.shyTimer === 1) {
            // Re-emerge from a slightly different spot under the desk
            ghost.targetAnchorX = ghost.anchorX > 0.5 ? 0.24 + Math.random() * 0.18 : 0.52 + Math.random() * 0.22;
          }
        } else if (dist < 115 && hasPointer) {
          // Pointer got right on top of the ghost — duck shyly!
          ghost.shyTimer = 68;
          ghost.targetPeek = 0.05;
        } else if (dist < radius * 1.05) {
          // Lamp light approaches: ghost peeks out curiously
          ghost.targetPeek = 0.92;
        } else {
          // Quietly half-peeking in the dark
          ghost.targetPeek = 0.36 + Math.sin(now * 0.0012) * 0.06;
        }

        ghost.peek += (ghost.targetPeek - ghost.peek) * 0.06;
        if (ghost.peek < 0.14) {
          ghost.anchorX += (ghost.targetAnchorX - ghost.anchorX) * 0.09;
        }
        ghost.blink = (now % 4800) > 4660 ? 1 : 0;
      } else {
        ghost.peek = 0.72;
      }

      // Visibility boosted smoothly when lit by the lamp circle
      const lit = Math.max(0, 1 - dist / (radius * 1.15));
      const ghostAlpha = (0.14 + lit * 0.34) * Math.min(1, ghost.peek * 1.25);
      const lookNorm = Math.max(1, dist);
      drawGhost(gx, gy, 0.72, dx / lookNorm, dy / lookNorm, ghostAlpha);

      // Floating dust motes caught in the lamp beam
      for (const m of motes) {
        if (!reduced) {
          m.x = (m.x + m.vx + 1) % 1;
          m.y = (m.y + m.vy + 1) % 1;
        }
        const mx = m.x * w;
        const my = m.y * h;
        const mDist = Math.hypot(mx - pointer.x, my - pointer.y);
        const mLit = Math.max(0, 1 - mDist / radius);
        const alpha = m.a * (0.28 + mLit * 1.45);
        ctx.fillStyle = mLit > 0.35 ? `rgba(241, 233, 214, ${alpha})` : `rgba(124, 227, 139, ${alpha * 0.75})`;
        ctx.beginPath();
        ctx.arc(mx, my, m.r, 0, Math.PI * 2);
        ctx.fill();
      }
    }

    function loop(now) {
      if (!visible || document.hidden) {
        raf = 0;
        return;
      }
      draw(now);
      raf = requestAnimationFrame(loop);
    }

    function start() {
      if (!reduced && !raf && visible && !document.hidden) {
        raf = requestAnimationFrame(loop);
      }
    }

    hero.addEventListener("pointermove", (e) => {
      const rect = hero.getBoundingClientRect();
      pointer.tx = e.clientX - rect.left;
      pointer.ty = e.clientY - rect.top;
      hasPointer = true;
      if (reduced) draw(0);
    }, { passive: true });

    const heroObs = new IntersectionObserver((entries) => {
      visible = entries[0].isIntersecting;
      if (visible) start();
    }, { threshold: 0.02 });
    heroObs.observe(hero);

    document.addEventListener("visibilitychange", () => {
      if (!document.hidden && visible) start();
    });

    window.addEventListener("resize", resize);
    resize();
    start();
  }

  /* ---------------------------------------------------------------
     2. Hero swapping word (pauses off-screen / hidden / reduced)
     --------------------------------------------------------------- */
  const swapEl = document.getElementById("swap-word");
  if (swapEl && !reduced) {
    const words = ["mind", "models", "ghost", "tools"];
    let idx = 0;
    let swapVisible = true;
    let swapTimer = 0;

    function tickSwap() {
      if (!swapVisible || document.hidden) return;
      idx = (idx + 1) % words.length;
      swapEl.classList.add("out");
      window.setTimeout(() => {
        swapEl.textContent = words[idx];
        swapEl.classList.remove("out");
        swapEl.classList.add("in");
        requestAnimationFrame(() => {
          requestAnimationFrame(() => swapEl.classList.remove("in"));
        });
      }, 240);
    }

    const swapObs = new IntersectionObserver((entries) => {
      swapVisible = entries[0].isIntersecting;
      if (swapVisible && !swapTimer) {
        swapTimer = window.setInterval(tickSwap, 3100);
      } else if (!swapVisible && swapTimer) {
        clearInterval(swapTimer);
        swapTimer = 0;
      }
    }, { threshold: 0.1 });
    swapObs.observe(swapEl);
  }

  /* ---------------------------------------------------------------
     3. Interactive Hero Approval Mock (two real endings!)
     --------------------------------------------------------------- */
  const mockEl = document.getElementById("hero-mock");
  const mockGhost = document.getElementById("mock-ghost");
  const askCard = document.getElementById("ask-card");
  const askWait = document.getElementById("ask-wait");
  const outcome = document.getElementById("mock-outcome");
  const toolMeta = document.getElementById("tool-meta");
  const outcomeText = document.getElementById("outcome-text");
  const outcomeStats = document.getElementById("outcome-stats");
  const btnAllow = document.getElementById("btn-allow");
  const btnChat = document.getElementById("btn-chat");
  const btnDeny = document.getElementById("btn-deny");
  const btnReplay = document.getElementById("btn-replay");

  let streamTimer = 0;

  function renderEnding(kind) {
    if (streamTimer) clearInterval(streamTimer);
    askCard.hidden = true;
    askWait.hidden = true;
    outcome.hidden = false;

    const allowed = kind === "allow" || kind === "chat";
    toolMeta.textContent = kind === "chat" ? "0.1 s · allowed in chat" : allowed ? "0.1 s" : "refused";
    toolMeta.classList.toggle("denied", !allowed);

    const fullText = allowed
      ? "Done. The packing list is a new page in Paperloft under Trips, with 9 items grouped into clothes, camera and papers."
      : "Okay, I left your notes as they were. Here is the list so you can copy it: 4 shirts, a rain jacket and a camera battery.";
    const stats = allowed
      ? "43 tok/s · 24 tokens · Qwen3.5 9B"
      : "0 changes made · 26 tokens · Qwen3.5 9B";

    btnReplay.textContent = allowed ? "Try pressing Don't ↺" : "Try pressing Allow ↺";

    if (reduced) {
      mockGhost.dataset.state = "done";
      outcomeText.textContent = fullText;
      outcomeStats.textContent = stats;
      return;
    }

    mockGhost.dataset.state = "writing";
    outcomeText.textContent = "";
    outcomeStats.textContent = "writing...";
    const tokens = fullText.split(" ");
    let i = 0;
    streamTimer = window.setInterval(() => {
      i += 1;
      outcomeText.textContent = tokens.slice(0, i).join(" ");
      if (i >= tokens.length) {
        clearInterval(streamTimer);
        streamTimer = 0;
        mockGhost.dataset.state = "done";
        outcomeStats.textContent = stats;
      }
    }, 34);
  }

  function resetMock() {
    if (streamTimer) {
      clearInterval(streamTimer);
      streamTimer = 0;
    }
    outcome.hidden = true;
    askCard.hidden = false;
    askWait.hidden = false;
    mockGhost.dataset.state = "approval";
  }

  if (btnAllow && btnChat && btnDeny && btnReplay) {
    btnAllow.addEventListener("click", () => renderEnding("allow"));
    btnChat.addEventListener("click", () => renderEnding("chat"));
    btnDeny.addEventListener("click", () => renderEnding("deny"));
    btnReplay.addEventListener("click", resetMock);
  }

  // Gentle 3D tilt on mock window (pauses on interactive buttons & reduced motion)
  if (mockEl && !reduced) {
    mockEl.addEventListener("pointermove", (e) => {
      if (e.target.closest("button")) {
        mockEl.style.transform = "";
        return;
      }
      const r = mockEl.getBoundingClientRect();
      const x = (e.clientX - r.left) / r.width - 0.5;
      const y = (e.clientY - r.top) / r.height - 0.5;
      mockEl.style.transform = `rotateY(${(x * 5.5).toFixed(2)}deg) rotateX(${(-y * 4.5).toFixed(2)}deg)`;
    }, { passive: true });
    mockEl.addEventListener("pointerleave", () => {
      mockEl.style.transform = "";
    });
  }

  /* ---------------------------------------------------------------
     4. Feature cards pointer spotlight + micro-tilt
     --------------------------------------------------------------- */
  if (!reduced) {
    document.querySelectorAll(".card").forEach((card) => {
      card.addEventListener("pointermove", (e) => {
        const r = card.getBoundingClientRect();
        const px = e.clientX - r.left;
        const py = e.clientY - r.top;
        card.style.setProperty("--mx", `${px}px`);
        card.style.setProperty("--my", `${py}px`);
        const rx = ((py / r.height) - 0.5) * -3.5;
        const ry = ((px / r.width) - 0.5) * 3.5;
        card.style.transform = `perspective(700px) rotateX(${rx.toFixed(2)}deg) rotateY(${ry.toFixed(2)}deg) translateY(-2px)`;
      }, { passive: true });
      card.addEventListener("pointerleave", () => {
        card.style.transform = "";
      });
    });
  }

  /* ---------------------------------------------------------------
     5. Screens filter tabs + keyboard navigation
     --------------------------------------------------------------- */
  const tabList = document.querySelector('.tabs[role="tablist"]');
  const tabs = tabList ? Array.from(tabList.querySelectorAll('[role="tab"]')) : [];
  const desktopPanel = document.getElementById("panel-desktop");
  const phonePanel = document.getElementById("panel-phone");
  const figures = desktopPanel ? Array.from(desktopPanel.querySelectorAll(".shot-figure")) : [];

  function activateTab(tab) {
    const target = tab.dataset.shot;
    tabs.forEach((t) => t.setAttribute("aria-selected", String(t === tab)));

    if (target === "phone") {
      desktopPanel.hidden = true;
      phonePanel.hidden = false;
    } else {
      phonePanel.hidden = true;
      desktopPanel.hidden = false;
      desktopPanel.setAttribute("aria-labelledby", tab.id);
      figures.forEach((fig) => {
        const match = fig.dataset.panel === target;
        fig.hidden = !match;
        fig.classList.toggle("is-active", match);
      });
    }
  }

  tabs.forEach((tab, idx) => {
    tab.addEventListener("click", () => activateTab(tab));
    tab.addEventListener("keydown", (e) => {
      if (e.key === "ArrowRight" || e.key === "ArrowLeft") {
        e.preventDefault();
        const next = tabs[(idx + (e.key === "ArrowRight" ? 1 : -1) + tabs.length) % tabs.length];
        next.focus();
        activateTab(next);
      }
    });
  });

  /* ---------------------------------------------------------------
     6. Stats count-up + scroll reveals
     --------------------------------------------------------------- */
  const reveals = document.querySelectorAll(".reveal");
  if (reduced) {
    reveals.forEach((el) => el.classList.add("shown"));
  } else {
    const revObs = new IntersectionObserver((entries, obs) => {
      entries.forEach((entry) => {
        if (entry.isIntersecting) {
          entry.target.classList.add("shown");
          obs.unobserve(entry.target);
        }
      });
    }, { threshold: 0.08, rootMargin: "0px 0px -30px 0px" });
    reveals.forEach((el) => revObs.observe(el));
  }

  const statEls = document.querySelectorAll(".stat b[data-count]");
  function animateCount(el) {
    const target = Number(el.dataset.count || 0);
    const suffix = el.dataset.suffix || "";
    if (reduced || target === 0) {
      el.textContent = `${target}${suffix}`;
      return;
    }
    const dur = 520;
    const start = performance.now();
    function step(now) {
      const p = Math.min(1, (now - start) / dur);
      const eased = 1 - Math.pow(1 - p, 3);
      el.textContent = `${Math.round(target * eased)}${suffix}`;
      if (p < 1) requestAnimationFrame(step);
    }
    requestAnimationFrame(step);
  }

  if (statEls.length) {
    if (reduced) {
      statEls.forEach(animateCount);
    } else {
      const statsObs = new IntersectionObserver((entries, obs) => {
        entries.forEach((entry) => {
          if (entry.isIntersecting) {
            animateCount(entry.target);
            obs.unobserve(entry.target);
          }
        });
      }, { threshold: 0.4 });
      statEls.forEach((el) => statsObs.observe(el));
    }
  }

  /* ---------------------------------------------------------------
     7. Pause marquee when off-screen or hidden
     --------------------------------------------------------------- */
  const marquee = document.querySelector(".marquee");
  if (marquee && !reduced) {
    const mqObs = new IntersectionObserver((entries) => {
      marquee.classList.toggle("paused", !entries[0].isIntersecting);
    }, { threshold: 0.01 });
    mqObs.observe(marquee);
  }

  /* ---------------------------------------------------------------
     8. Copy buttons (Clipboard API + textarea fallback for HTTP)
     --------------------------------------------------------------- */
  async function copyText(text) {
    if (navigator.clipboard && window.isSecureContext) {
      try {
        await navigator.clipboard.writeText(text);
        return;
      } catch {
        // Fall through to textarea fallback when clipboard permission is unavailable
      }
    }
    const ta = document.createElement("textarea");
    ta.value = text;
    ta.setAttribute("readonly", "");
    ta.style.position = "fixed";
    ta.style.top = "-9999px";
    document.body.appendChild(ta);
    ta.select();
    try {
      if (!document.execCommand("copy")) throw new Error("copy failed");
    } finally {
      ta.remove();
    }
  }

  document.querySelectorAll(".copy-btn").forEach((btn) => {
    btn.addEventListener("click", async () => {
      const raw = btn.dataset.copy || "";
      try {
        await copyText(raw);
        const orig = btn.textContent;
        btn.textContent = "Copied";
        btn.classList.add("copied");
        window.setTimeout(() => {
          btn.textContent = orig;
          btn.classList.remove("copied");
        }, 1600);
      } catch {
        btn.textContent = "Failed";
      }
    });
  });
})();
