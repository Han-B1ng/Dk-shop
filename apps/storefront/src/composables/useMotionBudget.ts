import { onBeforeUnmount, onMounted, ref, type Ref } from "vue";

export function useMotionBudget(root: Ref<HTMLElement | undefined>) {
  const idle = ref(false);
  let observer: IntersectionObserver | undefined;
  let inView = true;

  function update() {
    idle.value = document.hidden || !inView;
  }

  function observe() {
    const stage = root.value?.querySelector(".atmosphere");
    if (!stage || !("IntersectionObserver" in window)) return;
    const next = new IntersectionObserver(
      ([entry]) => {
        if (observer !== next) return;
        inView = entry.isIntersecting;
        update();
      },
      { rootMargin: "80px" },
    );
    observer = next;
    next.observe(stage);
  }

  onMounted(() => {
    update();
    observe();
    document.addEventListener("visibilitychange", update);
  });
  onBeforeUnmount(() => {
    observer?.disconnect();
    document.removeEventListener("visibilitychange", update);
  });

  return idle;
}
