import { onMounted, onBeforeUnmount, ref } from "vue";

export function useScrollHeader() {
  const scrolled = ref(false);
  const progress = ref(0);
  const inSections = ref(false);
  let frame = 0;
  let observer: ResizeObserver | undefined;

  function update() {
    frame = 0;
    scrolled.value = scrollY > 24;
    const compactHeight = innerWidth <= 760 ? 68 : innerHeight <= 720 ? 64 : 76;
    const bar = document.querySelector(
      ".featured-section + .chapter .section-bar",
    );
    inSections.value =
      scrolled.value &&
      !!bar &&
      bar.getBoundingClientRect().top <= compactHeight;
    const range = document.documentElement.scrollHeight - innerHeight;
    progress.value = range > 0 ? Math.min(1, Math.max(0, scrollY / range)) : 0;
  }

  function schedule() {
    if (!frame) frame = requestAnimationFrame(update);
  }

  onMounted(() => {
    update();
    window.addEventListener("scroll", schedule, { passive: true });
    window.addEventListener("resize", schedule);
    if ("ResizeObserver" in window) {
      observer = new ResizeObserver(schedule);
      observer.observe(document.body);
    }
  });
  onBeforeUnmount(() => {
    cancelAnimationFrame(frame);
    observer?.disconnect();
    window.removeEventListener("scroll", schedule);
    window.removeEventListener("resize", schedule);
  });

  return { scrolled, inSections, progress, schedule };
}
