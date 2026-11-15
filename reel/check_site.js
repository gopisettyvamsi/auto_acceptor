// Drives a real Chrome in real time (Chrome DevTools Protocol) to test the download page's slider:
// does it advance by itself, with and without the reduced-motion setting, and what does it look like.
// Run: node reel/check_site.js [baseUrl]      (a web server must serve public/ at baseUrl)
const { spawn } = require("child_process");
const fs = require("fs"), os = require("os"), path = require("path");

const CHROME = "C:/Program Files/Google/Chrome/Application/chrome.exe";
const BASE = process.argv[2] || "http://localhost:3100";
const OUT = path.join(__dirname, "preview");
fs.mkdirSync(OUT, { recursive: true });
const sleep = (ms) => new Promise((r) => setTimeout(r, ms));

async function main() {
  const profile = fs.mkdtempSync(path.join(os.tmpdir(), "chk-"));
  const chrome = spawn(CHROME, ["--headless=new", "--disable-gpu", "--remote-debugging-port=9333", "--user-data-dir=" + profile,
    "--window-size=1300,1300", "--hide-scrollbars", "about:blank"], { stdio: "ignore" });
  try {
    let page;
    for (let i = 0; i < 30 && !page; i++) {
      await sleep(500);
      try { page = (await (await fetch("http://127.0.0.1:9333/json")).json()).find((t) => t.type === "page"); } catch (e) { /* not up yet */ }
    }
    if (!page) throw new Error("Chrome did not start");
    const ws = new WebSocket(page.webSocketDebuggerUrl);
    await new Promise((r) => (ws.onopen = r));
    let id = 0; const wait = new Map();
    ws.onmessage = (m) => { const d = JSON.parse(m.data); if (d.id && wait.has(d.id)) { wait.get(d.id)(d); wait.delete(d.id); } };
    const send = (method, params = {}) => new Promise((res) => { const n = ++id; wait.set(n, res); ws.send(JSON.stringify({ id: n, method, params })); });
    const evalJs = async (expr) => (await send("Runtime.evaluate", { expression: expr, returnByValue: true, awaitPromise: true })).result.result.value;
    const shot = async (name) => fs.writeFileSync(path.join(OUT, name + ".png"), Buffer.from((await send("Page.captureScreenshot", { format: "png" })).result.data, "base64"));
    await send("Page.enable"); await send("Runtime.enable");

    // the tracker records which slide is active and when
    const tracker = `(function(){ window.__seen=[]; var t0=Date.now(), last=-1;
      setInterval(function(){ var a=[].slice.call(document.querySelectorAll(".slide")); var k=a.findIndex(function(x){return x.classList.contains("active");});
        if(k!==last){ window.__seen.push(k+"@"+((Date.now()-t0)/1000).toFixed(1)+"s"); last=k; } },100); })()`;

    const results = {};
    for (const mode of ["reduce", "no-preference"]) {
      await send("Emulation.setEmulatedMedia", { features: [{ name: "prefers-reduced-motion", value: mode }] });
      await send("Emulation.setDeviceMetricsOverride", { width: 1300, height: 1300, deviceScaleFactor: 1, mobile: false });
      await send("Page.navigate", { url: BASE + "/index.html" });
      await sleep(2500);
      await evalJs(tracker);
      // speed the 6 s timer up to 2 s so the run is short: restart the bar with a shorter animation
      await evalJs(`(function(){ var b=document.querySelector(".bar i"); b.style.animationDuration="2s"; b.style.animation="none"; void b.offsetWidth; b.style.animation=""; b.style.animationDuration="2s"; })()`);
      await sleep(9500);
      const seen = await evalJs("window.__seen.join(' ')");
      const tr = await evalJs(`getComputedStyle(document.querySelector(".slide")).transitionDuration`);
      const mq = await evalJs(`matchMedia("(prefers-reduced-motion: reduce)").matches`);
      results[mode] = { reducedMotionMatches: mq, slideSequence: seen, slideTransition: tr };
      if (mode === "no-preference") {
        await evalJs(`document.getElementById("pause").click()`);
        const before = await evalJs(`(function(){var a=[].slice.call(document.querySelectorAll(".slide"));return a.findIndex(function(x){return x.classList.contains("active");});})()`);
        await sleep(4500);
        const after = await evalJs(`(function(){var a=[].slice.call(document.querySelectorAll(".slide"));return a.findIndex(function(x){return x.classList.contains("active");});})()`);
        results[mode].pausedStaysOnSlide = before === after;
        await evalJs(`document.getElementById("pause").click()`);
        await sleep(7500);   // the real timer is 6 s, and the bar carries on from where it was paused
        const resumed = await evalJs(`(function(){var a=[].slice.call(document.querySelectorAll(".slide"));return a.findIndex(function(x){return x.classList.contains("active");});})()`);
        results[mode].playAdvancesAgain = resumed !== after;
      }
    }

    // pictures: desktop, then a phone
    await send("Emulation.setEmulatedMedia", { features: [{ name: "prefers-reduced-motion", value: "no-preference" }] });
    await send("Emulation.setDeviceMetricsOverride", { width: 1300, height: 1250, deviceScaleFactor: 1, mobile: false });
    await send("Page.navigate", { url: BASE + "/index.html" });
    await sleep(2500);
    await evalJs(`document.getElementById("pause").click(); document.getElementById("slider").scrollIntoView(); document.querySelectorAll(".dots button")[2].click()`);
    await sleep(900);
    await shot("slider_desktop_3");
    await evalJs(`document.querySelectorAll(".dots button")[5].click()`); await sleep(900);
    await shot("slider_desktop_6");
    await send("Emulation.setDeviceMetricsOverride", { width: 390, height: 1100, deviceScaleFactor: 2, mobile: true });
    await send("Page.navigate", { url: BASE + "/index.html" });
    await sleep(2500);
    await evalJs(`document.getElementById("pause").click(); document.getElementById("slider").scrollIntoView(); document.querySelectorAll(".dots button")[3].click()`);
    await sleep(900);
    await shot("slider_phone_4");
    results.phone = await evalJs(`JSON.stringify({viewport: document.documentElement.clientWidth, scrollWidth: document.documentElement.scrollWidth})`);
    console.log(JSON.stringify(results, null, 2));
  } finally {
    chrome.kill();
    await sleep(500);
    try { fs.rmSync(profile, { recursive: true, force: true }); } catch (e) { /* in use */ }
  }
}
main().catch((e) => { console.error("FAILED:", e.message); process.exit(1); });
