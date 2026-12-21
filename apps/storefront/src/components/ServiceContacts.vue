<script setup lang="ts">
import { computed, nextTick, ref } from "vue";
import { useShop } from "../shop";
import { moveSpotlight } from "../composables/useSpotlight";
import Icon from "./Icon.vue";
import ToastMessage from "./ToastMessage.vue";

type Contact = {
  kind: "telegram" | "wechat" | "mail";
  title: string;
  account: string;
  copyLabel: string;
  href?: string;
};

const shop = useShop();
const channels = computed(() => {
  const contacts: Contact[] = [
    {
      kind: "telegram",
      title: "Telegram",
      account: "@HAN_B1NG",
      copyLabel: "Telegram 用户名",
      href: shop.site?.telegram
        ? shop.contact("定制服务")
        : "https://t.me/HAN_B1NG",
    },
  ];
  if (shop.site?.wechat) {
    contacts.push({
      kind: "wechat",
      title: "微信",
      account: shop.site.wechat,
      copyLabel: "微信号",
    });
  }
  if (shop.site?.email) {
    contacts.push({
      kind: "mail",
      title: "邮件",
      account: shop.site.email,
      copyLabel: "邮箱",
      href: "mailto:" + shop.site.email,
    });
  }
  return contacts;
});
const selected = ref<Contact>();
const dialog = ref<HTMLDialogElement>();

async function open(contact: Contact) {
  selected.value = contact;
  await nextTick();
  if (dialog.value && !dialog.value.open) dialog.value.showModal();
}
</script>

<template>
  <div class="social-grid">
    <button
      v-for="channel in channels"
      :key="channel.kind"
      class="social-card contact-card"
      type="button"
      aria-haspopup="dialog"
      @pointermove="moveSpotlight"
      @click="open(channel)"
    >
      <span class="social-top"><Icon :name="channel.kind" /></span>
      <span class="social-body"
        ><strong>{{ channel.title }}</strong
        ><span>{{ channel.account }}</span></span
      >
      <span class="social-bottom">
        <span>{{
          channel.kind === "telegram" ? "查看二维码" : "查看联系方式"
        }}</span>
        <span class="card-link"
          ><Icon :name="channel.kind === 'telegram' ? 'qr' : 'arrow-right'"
        /></span>
      </span>
    </button>
    <a
      class="social-card contact-card"
      :href="shop.site?.homepage || 'https://hanb1ng.com'"
      target="_blank"
      rel="noopener"
      @pointermove="moveSpotlight"
    >
      <span class="social-top"><Icon name="globe" /></span>
      <span class="social-body"
        ><strong>个人主页</strong><span>Han_B1ng</span></span
      >
      <span class="social-bottom"
        ><span>访问主页</span
        ><span class="card-link"><Icon name="arrow-up-right" /></span
      ></span>
    </a>
  </div>

  <div class="share-strip service-strip" @pointermove="moveSpotlight">
    <span class="share-decoration" aria-hidden="true">✳</span>
    <div>
      <h3>一对一需求咨询</h3>
      <p>
        发来你的使用场景、参考样例或期望上线时间，沟通方案与报价后再决定是否启动合作。
      </p>
    </div>
    <button
      type="button"
      class="btn-secondary"
      aria-haspopup="dialog"
      @click="open(channels[0])"
    >
      Telegram 咨询 <Icon name="arrow-up-right" />
    </button>
  </div>

  <Teleport to="body">
    <dialog
      ref="dialog"
      class="modal-backdrop"
      aria-labelledby="contact-title"
      @click.self="dialog?.close()"
    >
      <div v-if="selected" class="modal-panel">
        <button
          type="button"
          class="icon-button close-button"
          aria-label="关闭"
          autofocus
          @click="dialog?.close()"
        >
          <Icon name="close" />
        </button>
        <Icon :name="selected.kind" />
        <h2 id="contact-title">{{ selected.title }}</h2>
        <div v-if="selected.kind === 'telegram'" class="qr-frame">
          <img
            src="/telegram-qr.png"
            alt="Telegram @HAN_B1NG 二维码"
            loading="lazy"
            decoding="async"
          />
        </div>
        <p class="account-line">{{ selected.account }}</p>
        <div class="modal-actions">
          <button
            class="btn-secondary"
            type="button"
            @click="shop.copy(selected.account, selected.copyLabel)"
          >
            <Icon name="copy" />复制{{ selected.copyLabel }}
          </button>
          <a
            v-if="selected.href"
            class="btn-primary"
            :href="selected.href"
            target="_blank"
            rel="noopener"
          >
            {{ selected.kind === "mail" ? "写邮件" : "打开 Telegram" }}
            <Icon name="arrow-up-right" />
          </a>
        </div>
      </div>
      <ToastMessage />
    </dialog>
  </Teleport>
</template>
