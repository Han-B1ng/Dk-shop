import { createApp } from "vue";
import {
  ElButton,
  ElDialog,
  ElInput,
  ElInputNumber,
  ElOption,
  ElPagination,
  ElSelect,
  ElTable,
  ElTableColumn,
  ElTabPane,
  ElTabs,
} from "element-plus";
import "element-plus/dist/index.css";
import App from "./App.vue";
const app = createApp(App);
for (const component of [
  ElButton,
  ElDialog,
  ElInput,
  ElInputNumber,
  ElOption,
  ElPagination,
  ElSelect,
  ElTable,
  ElTableColumn,
  ElTabPane,
  ElTabs,
])
  app.use(component);
app.mount("#app");
