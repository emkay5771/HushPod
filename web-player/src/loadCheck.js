// HushPod Web Player: says so when the page's own code doesn't load, instead of staying blank.
(() => {
  const fail = () => {
    if (document.querySelector(".view.active")) return; // The page did start.
    document.getElementById("view-problem").classList.add("active");
  };
  document.getElementById("reloadBtn").addEventListener("click", () => location.reload());
  // When a blocker stops any file the page needs, the browser reports it on the script tag.
  window.addEventListener("error", (e) => e.target instanceof HTMLScriptElement && fail(), true);
  // Some blockers answer with an empty file, which breaks the page without a failed download.
  window.addEventListener("load", () => setTimeout(fail, 8000));
})();
