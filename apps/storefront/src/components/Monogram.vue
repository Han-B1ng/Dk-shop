<template>
  <svg
    viewBox="0 0 360 300"
    aria-hidden="true"
    class="mx-auto w-full max-w-[410px]"
  >
    <defs>
      <linearGradient id="chrome" x2=".85" y2="1">
        <stop stop-color="#fff" />
        <stop offset=".23" stop-color="#888d99" />
        <stop offset=".41" stop-color="#f6f7fa" />
        <stop offset=".58" stop-color="#70747e" />
        <stop offset=".82" stop-color="#e7e9ee" />
        <stop offset="1" stop-color="#838791" />
      </linearGradient>
      <path
        id="letter"
        d="M105 76H151V130H209V76H255V224H209V170H151V224H105Z"
      />
    </defs>
    <g fill="none" stroke="var(--line-strong)">
      <circle cx="180" cy="150" r="142" stroke-dasharray="1 6" />
      <circle cx="180" cy="150" r="126" />
      <path d="M0 150H360M180 0V300" stroke-dasharray="3 6" />
    </g>
    <g
      transform="translate(180 150) skewY(-9) translate(-180 -150)"
      stroke-linejoin="round"
    >
      <use
        href="#letter"
        y="10"
        fill="#383b44"
        stroke="#24262b"
        stroke-width="7"
        style="filter: drop-shadow(0 12px 9px var(--shadow))"
      />
      <use
        href="#letter"
        y="5"
        fill="#777b88"
        stroke="url(#chrome)"
        stroke-width="6"
      />
      <use href="#letter" fill="url(#chrome)" stroke="#fff" stroke-width="2" />
      <use href="#letter" fill="none" stroke="#373945" opacity=".32" />
    </g>
  </svg>
</template>
