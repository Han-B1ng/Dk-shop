import { nextTick, ref } from "vue";

type Theme = "dark" | "light";

export function useTheme() {
  const root = document.documentElement;
  const dark = ref(root.dataset.theme !== "light");
  let busy = false;

  function apply(theme: Theme) {
    dark.value = theme === "dark";
    root.dataset.theme = theme;
    document
      .querySelector('meta[name="theme-color"]')
      ?.setAttribute("content", dark.value ? "#0b0c0e" : "#f3f2ef");
    try {
      localStorage.hanb1ng_shop_theme = theme;
    } catch {
      // Theme switching still works when storage is disabled.
    }
    return nextTick();
  }

  async function toggleTheme(event: MouseEvent) {
    if (busy) return;
    const theme = dark.value ? "light" : "dark";
    if (
      !document.startViewTransition ||
      matchMedia("(prefers-reduced-motion: reduce)").matches
    ) {
      await apply(theme);
      return;
    }

    const bounds = (event.currentTarget as HTMLElement).getBoundingClientRect();
    const x = bounds.left + bounds.width / 2;
    const y = bounds.top + bounds.height / 2;
    const radius = Math.hypot(
      Math.max(x, innerWidth - x),
      Math.max(y, innerHeight - y),
    );

    busy = true;
    root.classList.add("theme-transitioning");
    try {
      const transition = document.startViewTransition(() => apply(theme));
      try {
        await transition.ready;
        await root.animate(
          {
            clipPath: [
              `circle(0px at ${x}px ${y}px)`,
              `circle(${radius}px at ${x}px ${y}px)`,
            ],
          },
          {
            duration: 650,
            easing: "cubic-bezier(.22,1,.36,1)",
            pseudoElement: "::view-transition-new(root)",
          },
        ).finished;
      } finally {
        await transition.finished;
      }
    } catch {
      if (root.dataset.theme !== theme) await apply(theme);
    } finally {
      root.classList.remove("theme-transitioning");
      busy = false;
    }
  }

  return { dark, toggleTheme };
}
