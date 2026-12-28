// HushPod Web Player: light or dark. Runs before the page is drawn, so it never flashes the wrong one.
(() => {
  const system = window.matchMedia("(prefers-color-scheme: light)");
  const apply = () => {
    const choice = localStorage.getItem("hp_theme") || "dark";
    const light = choice === "light" || (choice === "system" && system.matches);
    document.documentElement.dataset.theme = light ? "light" : "dark";
    document.querySelector('meta[name="theme-color"]')?.setAttribute("content", light ? "#f4f6fb" : "#151a26");
  };
  system.addEventListener("change", apply);
  window.addEventListener("hp-theme", apply);
  apply();
})();
