export function moveSpotlight(event: PointerEvent) {
  if (event.pointerType === "touch") return;
  const card = event.currentTarget as HTMLElement;
  const bounds = card.getBoundingClientRect();
  card.style.setProperty("--spot-x", `${event.clientX - bounds.left}px`);
  card.style.setProperty("--spot-y", `${event.clientY - bounds.top}px`);
}
