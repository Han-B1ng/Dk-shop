import { nextTick, onBeforeUnmount, onMounted, ref } from "vue";

export function useHeaderLight() {
  const track = ref<HTMLElement>();
  const beam = ref<HTMLElement>();
  const startupBeam = ref<HTMLElement>();
  const starting = ref(false);
  const active = ref(false);
  const handingOff = ref(false);
  const motion = matchMedia("(prefers-reduced-motion: reduce)");
  let handoff: Animation | undefined;

  async function activate() {
    active.value = true;
    if (!starting.value) return;
    const from = startupBeam.value?.getBoundingClientRect();
    const opacity = startupBeam.value
      ? getComputedStyle(startupBeam.value).opacity
      : "0";
    handingOff.value = !!from && !motion.matches;
    starting.value = false;
    if (!handingOff.value || !from) return;

    await nextTick();
    if (!beam.value?.animate || !track.value) {
      handingOff.value = false;
      return;
    }
    const left = track.value.getBoundingClientRect().left;
    const to = beam.value.getBoundingClientRect();
    handoff = beam.value.animate(
      [
        {
          left: `${from.left - left}px`,
          width: `${from.width}px`,
          transform: "none",
          opacity,
        },
        {
          left: `${to.left - left}px`,
          width: `${to.width}px`,
          transform: "none",
          opacity: 1,
        },
      ],
      { duration: 130, easing: "cubic-bezier(.12,.8,.2,1)", fill: "both" },
    );
    await handoff.finished.catch(() => {});
    handoff.cancel();
    handingOff.value = false;
  }

  function onWheel(event: WheelEvent) {
    if (
      event.deltaY > 0 &&
      !event.ctrlKey &&
      !document.querySelector("dialog[open]")
    )
      void activate();
  }

  function onScroll() {
    if (scrollY > 0) void activate();
  }

  function syncMotion() {
    if (motion.matches) {
      starting.value = false;
      handoff?.cancel();
    }
  }

  onMounted(() => {
    active.value = scrollY > 0;
    starting.value = !active.value && !motion.matches;
    window.addEventListener("wheel", onWheel, { passive: true });
    window.addEventListener("scroll", onScroll, { passive: true });
    motion.addEventListener("change", syncMotion);
  });
  onBeforeUnmount(() => {
    window.removeEventListener("wheel", onWheel);
    window.removeEventListener("scroll", onScroll);
    motion.removeEventListener("change", syncMotion);
    handoff?.cancel();
  });

  function finishSweep() {
    starting.value = false;
  }

  return {
    track,
    beam,
    startupBeam,
    starting,
    active,
    handingOff,
    finishSweep,
  };
}
