// Gets the app going again when a file of its build is missing, as happens
// while a release spreads or in a tab left open across one. A plain script
// outside the build, so it runs even when none of the app's own do.
;(() => {
  const key = "chek.reloads"
  const recently = 10 * 60 * 1000
  // A release takes a moment to reach everywhere, so each try waits longer.
  const waits = [0, 2_000, 5_000, 15_000, 30_000]
  let reloading = false

  const built = (address) =>
    typeof address === "string" && new URL(address, location.href).pathname.includes("/assets/")

  // The browser may have kept a wrong file under the right name, which only
  // a request that skips its cache replaces.
  const refetch = () =>
    Promise.allSettled(
      [...document.querySelectorAll("script[src], link[href]")]
        .map((element) => element.src || element.href)
        .filter(built)
        .map((address) =>
          fetch(address, { cache: "reload", signal: AbortSignal.timeout(10_000) }).then((file) =>
            file.blob(),
          ),
        ),
    )

  /** Loads this address again, or answers false offline or once that hasn't helped. */
  window.chekRecover = () => {
    if (reloading) return true
    if (!navigator.onLine) return false
    let wait
    try {
      const reloads = JSON.parse(sessionStorage.getItem(key) ?? "[]").filter(
        (time) => Date.now() - time < recently,
      )
      wait = waits[reloads.length]
      if (wait === undefined) return false
      sessionStorage.setItem(key, JSON.stringify([...reloads, Date.now() + wait]))
    } catch {
      // Without the count, reloading could go on forever.
      return false
    }
    reloading = true
    // The address is read once the router has moved to it. Someone who has
    // left it by the time the wait is over is doing something else.
    setTimeout(() => {
      const address = location.href
      setTimeout(async () => {
        await refetch()
        if (location.href === address) location.reload()
        else reloading = false
      }, wait)
    })
    return true
  }

  function explain() {
    const root = document.getElementById("root")
    if (!root || root.hasChildNodes()) return
    const text = document.createElement("p")
    text.textContent = "Chek couldn't load. Check your connection, then try again."
    const button = document.createElement("button")
    button.textContent = "Try Again"
    button.style.cssText = "margin-top: 1rem; text-decoration: underline"
    button.onclick = () => void refetch().then(() => location.reload())
    root.style.cssText = "padding: 2rem; font-family: system-ui, sans-serif"
    root.setAttribute("role", "alert")
    root.append(text, button)
  }

  // The page's own script or styles didn't load. Files preloaded for later
  // are left out: they fail again where they're used, which main.tsx handles.
  addEventListener(
    "error",
    ({ target }) => {
      const needed =
        target instanceof HTMLScriptElement ||
        (target instanceof HTMLLinkElement && target.rel === "stylesheet")
      if (needed && built(target.src || target.href) && !window.chekRecover()) explain()
    },
    true,
  )
})()
