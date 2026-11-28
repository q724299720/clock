<script setup lang="ts">
import { computed, onMounted, reactive, ref } from "vue";
import { ElMessage } from "element-plus";
import {
  clearSession,
  createAlarm,
  deleteAlarm,
  fetchAlarmLogs,
  fetchAlarms,
  fetchAuditLogs,
  fetchUsers,
  hasStoredSession,
  login,
  logoutBestEffort,
  setSessionTokens,
  updateAlarm,
  updateUserStatus,
  type AlarmMutationPayload,
  type PageParams
} from "./api";

type TabKey = "users" | "alarms" | "logs" | "audits";

const tabKeys: TabKey[] = ["users", "alarms", "logs", "audits"];

type TabLoadState = {
  loaded: boolean;
  loading: boolean;
  error: string | null;
  requestId: number;
  controller: AbortController | null;
};

const pageSizeOptions = [10, 20, 50, 100];

const weekdayOptions = [
  { bit: 1, label: "周一" },
  { bit: 2, label: "周二" },
  { bit: 3, label: "周三" },
  { bit: 4, label: "周四" },
  { bit: 5, label: "周五" },
  { bit: 6, label: "周六" },
  { bit: 0, label: "周日" }
];

const advanceDayOptions = [
  { value: 1, label: "提前 1 天" },
  { value: 3, label: "提前 3 天" },
  { value: 7, label: "提前 7 天" }
];

const snoozeOptions = [
  { value: 0, label: "不贪睡" },
  { value: 5, label: "5 分钟" },
  { value: 10, label: "10 分钟" },
  { value: 15, label: "15 分钟" }
];

const loginForm = reactive({
  account: "",
  isEmail: true,
  password: ""
});

const authLoading = ref(false);
const activeTab = ref<TabKey>("alarms");
const search = ref("");
const loggedIn = ref(hasStoredSession());
const currentAdminId = ref<number | undefined>(undefined);

const users = ref<any[]>([]);
const alarms = ref<any[]>([]);
const logs = ref<any[]>([]);
const audits = ref<any[]>([]);

const totals = reactive<Record<TabKey, number>>({
  users: 0,
  alarms: 0,
  logs: 0,
  audits: 0
});

const paging = reactive<Record<TabKey, PageParams>>({
  users: { page: 1, pageSize: 20 },
  alarms: { page: 1, pageSize: 20 },
  logs: { page: 1, pageSize: 20 },
  audits: { page: 1, pageSize: 20 }
});

const tabState = reactive<Record<TabKey, TabLoadState>>({
  users: { loaded: false, loading: false, error: null, requestId: 0, controller: null },
  alarms: { loaded: false, loading: false, error: null, requestId: 0, controller: null },
  logs: { loaded: false, loading: false, error: null, requestId: 0, controller: null },
  audits: { loaded: false, loading: false, error: null, requestId: 0, controller: null }
});

const activeTabLoading = computed(() => tabState[activeTab.value].loading);

// Alarm create / edit dialog state
const alarmDialogVisible = ref(false);
const alarmDialogSaving = ref(false);
const editingAlarmId = ref<number | null>(null);
const alarmForm = reactive({
  userId: undefined as number | undefined,
  type: 1,
  title: "",
  note: "",
  triggerDateTime: null as Date | null,
  durationHours: 0,
  durationMinutes: 5,
  durationSeconds: 0,
  weekdayBitsList: [1, 2, 3, 4, 5] as number[],
  workdayCn: false,
  monthDay: 1,
  intervalMonths: 1,
  anniversaryCalendar: 0,
  intervalYears: 1,
  advanceDays: [] as number[],
  alertPolicy: 0,
  vibrate: true,
  volumeFade: false,
  snoozeMinutes: 5,
  enabled: true
});

const supportsAdvanceNotify = computed(() => [1, 4, 5].includes(alarmForm.type));

function resetAlarmFormForCreate() {
  editingAlarmId.value = null;
  const defaultTrigger = new Date(Date.now() + 30 * 60 * 1000);
  defaultTrigger.setSeconds(0, 0);
  alarmForm.userId = currentAdminId.value ?? users.value[0]?.id;
  alarmForm.type = 1;
  alarmForm.title = "";
  alarmForm.note = "";
  alarmForm.triggerDateTime = defaultTrigger;
  alarmForm.durationHours = 0;
  alarmForm.durationMinutes = 5;
  alarmForm.durationSeconds = 0;
  alarmForm.weekdayBitsList = [1, 2, 3, 4, 5];
  alarmForm.workdayCn = false;
  alarmForm.monthDay = defaultTrigger.getDate();
  alarmForm.intervalMonths = 1;
  alarmForm.anniversaryCalendar = 0;
  alarmForm.intervalYears = 1;
  alarmForm.advanceDays = [];
  alarmForm.alertPolicy = 0;
  alarmForm.vibrate = true;
  alarmForm.volumeFade = false;
  alarmForm.snoozeMinutes = 5;
  alarmForm.enabled = true;
}

function openCreateAlarmDialog() {
  resetAlarmFormForCreate();
  if (!tabState.users.loaded) {
    void loadTab("users");
  }
  alarmDialogVisible.value = true;
}

function openEditAlarmDialog(row: any) {
  editingAlarmId.value = row.id;
  alarmForm.userId = row.userId ?? currentAdminId.value;
  alarmForm.type = Number(row.type) || 1;
  alarmForm.title = row.title || "";
  alarmForm.note = row.note || "";
  const parsedDate = row.triggerTime ? new Date(row.triggerTime) : new Date(Date.now() + 30 * 60 * 1000);
  alarmForm.triggerDateTime = Number.isNaN(parsedDate.getTime()) ? new Date() : parsedDate;

  const dur = Math.max(Number(row.durationSec) || 0, 0);
  alarmForm.durationHours = Math.floor(dur / 3600);
  alarmForm.durationMinutes = Math.floor((dur % 3600) / 60);
  alarmForm.durationSeconds = dur % 60;

  const bits = Number(row.repeatWeekdays) || 0;
  alarmForm.weekdayBitsList = weekdayOptions
    .filter((d) => (bits & (1 << d.bit)) !== 0)
    .map((d) => d.bit);
  alarmForm.workdayCn = Number(row.scheduleMode) === 1;

  const monthBits = Number(row.repeatMonthDays) || 0;
  let pickedMonthDay = alarmForm.triggerDateTime.getDate();
  for (let d = 1; d <= 31; d += 1) {
    if ((monthBits & (1 << d)) !== 0) {
      pickedMonthDay = d;
      break;
    }
  }
  alarmForm.monthDay = pickedMonthDay;
  alarmForm.intervalMonths = Math.max(1, Number(row.intervalMonths) || 1);
  alarmForm.anniversaryCalendar = Number(row.anniversaryCalendar) === 1 ? 1 : 0;
  alarmForm.intervalYears = Math.max(1, Number(row.intervalYears) || 1);
  alarmForm.advanceDays = String(row.advanceNotifyDays || "")
    .split(",")
    .map((v) => Number(v.trim()))
    .filter((v) => [1, 3, 7].includes(v));
  alarmForm.alertPolicy = Number(row.alertPolicy) === 1 ? 1 : 0;
  alarmForm.vibrate = row.vibrate !== false;
  alarmForm.volumeFade = Boolean(row.volumeFade);
  alarmForm.snoozeMinutes = Number(row.snoozeMinutes ?? 5);
  alarmForm.enabled = Boolean(row.enabled);
  alarmDialogVisible.value = true;
}

function buildAlarmPayload(): AlarmMutationPayload | null {
  const title = alarmForm.title.trim();
  if (!title) {
    ElMessage.warning("请输入提醒名称");
    return null;
  }

  const type = alarmForm.type;
  let triggerIso: string | null = null;
  let durationSec: number | null = null;
  let repeatWeekdays = 0;
  let repeatMonthDays = 0;
  let scheduleMode = 0;

  if (type === 2) {
    durationSec =
      alarmForm.durationHours * 3600 +
      alarmForm.durationMinutes * 60 +
      alarmForm.durationSeconds;
    if (durationSec <= 0) {
      ElMessage.warning("倒计时时长需大于 0 秒");
      return null;
    }
    triggerIso = new Date(Date.now() + durationSec * 1000).toISOString();
  } else {
    if (!alarmForm.triggerDateTime) {
      ElMessage.warning("请选择提醒时间");
      return null;
    }
    const target = new Date(alarmForm.triggerDateTime.getTime());
    target.setSeconds(0, 0);
    if (type === 4) {
      const clampedDay = Math.min(alarmForm.monthDay, 28);
      target.setDate(clampedDay);
      repeatMonthDays = 1 << alarmForm.monthDay;
    } else if (type === 3) {
      scheduleMode = alarmForm.workdayCn ? 1 : 0;
      if (alarmForm.workdayCn) {
        repeatWeekdays = 0b0111110;
      } else {
        repeatWeekdays = alarmForm.weekdayBitsList.reduce((acc, bit) => acc | (1 << bit), 0);
        if (repeatWeekdays === 0) {
          ElMessage.warning("每周提醒请至少选择一天");
          return null;
        }
      }
    }
    triggerIso = target.toISOString();
  }

  const advanceNotifyDays =
    supportsAdvanceNotify.value && alarmForm.advanceDays.length > 0
      ? [...new Set(alarmForm.advanceDays)].sort((a, b) => a - b).join(",")
      : null;

  return {
    userId: editingAlarmId.value === null ? alarmForm.userId : undefined,
    type,
    title,
    note: alarmForm.note.trim() || null,
    triggerTime: triggerIso,
    durationSec,
    repeatWeekdays,
    repeatMonthDays,
    anniversaryCalendar: type === 5 ? alarmForm.anniversaryCalendar : 0,
    advanceNotifyDays,
    vibrate: alarmForm.vibrate,
    volumeFade: alarmForm.alertPolicy === 0 ? alarmForm.volumeFade : false,
    snoozeMinutes: alarmForm.snoozeMinutes,
    enabled: alarmForm.enabled,
    scheduleMode,
    alertPolicy: alarmForm.alertPolicy,
    intervalMonths: type === 4 ? Math.max(1, alarmForm.intervalMonths) : 1,
    intervalYears: type === 5 ? Math.max(1, alarmForm.intervalYears) : 1
  };
}

async function handleSaveAlarm() {
  const payload = buildAlarmPayload();
  if (!payload) return;

  alarmDialogSaving.value = true;
  try {
    if (editingAlarmId.value === null) {
      await createAlarm(payload);
      ElMessage.success("提醒已创建，手机端将在下次同步后自动调度");
    } else {
      await updateAlarm(editingAlarmId.value, payload);
      ElMessage.success("提醒已更新");
    }
    alarmDialogVisible.value = false;
    await loadTab("alarms", true);
  } catch (error) {
    handleApiError(error);
  } finally {
    alarmDialogSaving.value = false;
  }
}

async function handleToggleAlarmEnabled(row: any, nextEnabled: boolean) {
  const prev = row.enabled;
  row.enabled = nextEnabled;
  try {
    await updateAlarm(row.id, { enabled: nextEnabled });
    ElMessage.success(nextEnabled ? "已启用提醒" : "已停用提醒");
  } catch (error) {
    row.enabled = prev;
    handleApiError(error);
  }
}

async function handleLogin() {
  authLoading.value = true;
  try {
    const response = await login(loginForm);
    if (response.user.role !== "ADMIN") {
      ElMessage.error("该账号不是管理员，无法进入管理后台");
      return;
    }
    currentAdminId.value = response.user.id;
    setSessionTokens(response.accessToken, response.refreshToken);
    loggedIn.value = true;
    ElMessage.success(`已登录：${response.user.nickname || response.user.role}`);
    resetAllPages();
    resetTabState();
    await loadTab(activeTab.value);
  } catch (error) {
    handleApiError(error);
  } finally {
    authLoading.value = false;
  }
}

async function handleLogout() {
  await logoutBestEffort();
  clearSession();
  currentAdminId.value = undefined;
  loggedIn.value = false;
  users.value = [];
  alarms.value = [];
  logs.value = [];
  audits.value = [];
  resetAllPages();
  resetTabState();
}

function resetAllPages() {
  (Object.keys(paging) as TabKey[]).forEach((tab) => {
    paging[tab].page = 1;
  });
}

function clearData() {
  users.value = [];
  alarms.value = [];
  logs.value = [];
  audits.value = [];
}

function resetTabState() {
  tabKeys.forEach((tab) => {
    const state = tabState[tab];
    state.controller?.abort();
    state.loaded = false;
    state.loading = false;
    state.error = null;
    state.requestId += 1;
    state.controller = null;
  });
}

function isAbortError(error: unknown) {
  return error instanceof DOMException && error.name === "AbortError";
}

function errorMessage(error: unknown) {
  return error instanceof Error ? error.message : "加载失败，请稍后重试";
}

function handleApiError(error: unknown, tab?: TabKey) {
  if (isAbortError(error)) return;

  const message = errorMessage(error);
  if (tab) {
    tabState[tab].error = message;
  } else {
    ElMessage.error(message);
  }

  if (!hasStoredSession()) {
    loggedIn.value = false;
    clearData();
    resetAllPages();
    resetTabState();
  }
}

async function loadTab(tab: TabKey, force = false) {
  const state = tabState[tab];
  if (state.loaded && !force) return;

  state.controller?.abort();
  const controller = new AbortController();
  const requestId = state.requestId + 1;
  state.requestId = requestId;
  state.controller = controller;
  state.loading = true;
  state.error = null;

  try {
    if (tab === "users") {
      const data = await fetchUsers(search.value.trim(), paging.users, controller.signal);
      if (controller.signal.aborted || state.requestId !== requestId) return;
      users.value = data.items;
      totals.users = data.total;
    } else if (tab === "alarms") {
      const data = await fetchAlarms(search.value.trim(), paging.alarms, undefined, controller.signal);
      if (controller.signal.aborted || state.requestId !== requestId) return;
      alarms.value = data.items;
      totals.alarms = data.total;
    } else if (tab === "logs") {
      const data = await fetchAlarmLogs(paging.logs, undefined, controller.signal);
      if (controller.signal.aborted || state.requestId !== requestId) return;
      logs.value = data.items;
      totals.logs = data.total;
    } else {
      const data = await fetchAuditLogs(paging.audits, controller.signal);
      if (controller.signal.aborted || state.requestId !== requestId) return;
      audits.value = data.items;
      totals.audits = data.total;
    }
    state.loaded = true;
  } catch (error) {
    if (controller.signal.aborted || state.requestId !== requestId) return;
    handleApiError(error, tab);
  } finally {
    if (state.requestId === requestId) {
      state.loading = false;
      state.controller = null;
    }
  }
}

async function retryTab(tab: TabKey) {
  await loadTab(tab, true);
}

async function handleUserToggle(user: any) {
  try {
    await updateUserStatus(user.id, user.status === 0 ? 1 : 0);
    await loadTab("users", true);
  } catch (error) {
    handleApiError(error);
  }
}

async function handleDeleteAlarm(row: any) {
  try {
    await deleteAlarm(row.id);
    ElMessage.success("闹钟已软删除");
    await loadTab("alarms", true);
  } catch (error) {
    handleApiError(error);
  }
}

async function handleSearch() {
  paging[activeTab.value].page = 1;
  await loadTab(activeTab.value, true);
}

async function handleTabPageChange(tab: TabKey, page: number) {
  paging[tab].page = page;
  await loadTab(tab, true);
}

async function handleTabSizeChange(tab: TabKey, pageSize: number) {
  paging[tab].pageSize = pageSize;
  paging[tab].page = 1;
  await loadTab(tab, true);
}

async function handleTabChange(tabName: string | number) {
  const tab = String(tabName) as TabKey;
  if (tabKeys.includes(tab)) {
    await loadTab(tab);
  }
}

function formatDateTime(value?: string | null) {
  if (!value) return "-";
  const date = new Date(value);
  if (Number.isNaN(date.getTime())) return value;
  return date.toLocaleString("zh-CN", { hour12: false });
}

function formatDuration(totalSeconds?: number | null) {
  const seconds = Math.max(totalSeconds || 0, 0);
  const hour = Math.floor(seconds / 3600);
  const minute = Math.floor((seconds % 3600) / 60);
  const second = seconds % 60;
  return [hour, minute, second].map((part) => String(part).padStart(2, "0")).join(":");
}

function alarmTypeLabel(type: number) {
  return (
    {
      1: "单次",
      2: "倒计时",
      3: "每周",
      4: "每月",
      5: "纪念日"
    }[type] || `类型 ${type}`
  );
}

function userStatusLabel(status: number) {
  return status === 0 ? "启用" : "禁用";
}

function alarmStatusLabel(status: number) {
  return status === 0 ? "正常" : "已删除";
}

function alarmActionLabel(action: number) {
  return (
    {
      1: "触发",
      2: "关闭",
      3: "稍后提醒"
    }[action] || `动作 ${action}`
  );
}

function weekdayLabels(bits: number) {
  const orderedDays: Array<[number, string]> = [
    [1, "一"],
    [2, "二"],
    [3, "三"],
    [4, "四"],
    [5, "五"],
    [6, "六"],
    [0, "日"]
  ];
  return orderedDays
    .filter(([bit]) => (bits & (1 << bit)) !== 0)
    .map(([, label]) => `周${label}`);
}

function formatAlarmTime(row: any) {
  if (row.type === 2) {
    const duration = formatDuration(row.durationSec);
    const trigger = row.triggerTime ? `截止 ${formatDateTime(row.triggerTime)}` : "";
    return trigger ? `时长 ${duration} · ${trigger}` : `时长 ${duration}`;
  }
  return formatDateTime(row.triggerTime);
}

function formatAlarmCycle(row: any) {
  if (row.type === 1) return "一次性";
  if (row.type === 2) return "倒计时";
  if (row.type === 3) {
    if (row.scheduleMode === 1) return "法定工作日";
    if (row.repeatWeekdays === 127) return "每天";
    const days = weekdayLabels(row.repeatWeekdays || 0);
    return days.length > 0 ? days.join("、") : "每周";
  }
  if (row.type === 4) {
    const days: number[] = [];
    const bits = Number(row.repeatMonthDays) || 0;
    for (let d = 1; d <= 31; d += 1) {
      if ((bits & (1 << d)) !== 0) days.push(d);
    }
    const prefix = row.intervalMonths > 1 ? `每 ${row.intervalMonths} 个月` : "每月";
    return days.length > 0 ? `${prefix} ${days.join("、")} 日` : prefix;
  }
  if (row.type === 5) {
    const calendar = row.anniversaryCalendar === 1 ? "农历" : "公历";
    const base = row.intervalYears > 1 ? `每 ${row.intervalYears} 年` : "每年";
    return `${base} · ${calendar}`;
  }
  return "-";
}

function formatAdvanceDays(raw?: string | null) {
  if (!raw) return "-";
  const days = String(raw)
    .split(",")
    .map((v) => v.trim())
    .filter(Boolean);
  return days.length > 0 ? `提前 ${days.join("/")} 天` : "-";
}

onMounted(async () => {
  if (loggedIn.value) {
    await loadTab(activeTab.value);
  }
});
</script>

<template>
  <div class="page-shell">
    <div class="hero">
      <div>
        <p class="eyebrow">SmartClock 管理台</p>
        <h1>云端提醒管理后台</h1>
        <p class="subtitle">
          在这里统一创建、编辑与查看提醒、用户、提醒日志和后台审计记录，更改会自动同步至手机端。
        </p>
      </div>
      <div class="hero-actions">
        <el-button v-if="loggedIn" type="primary" @click="openCreateAlarmDialog">+ 新建提醒</el-button>
        <el-button v-if="loggedIn" type="danger" plain @click="handleLogout">退出登录</el-button>
      </div>
    </div>

    <el-card v-if="!loggedIn" shadow="never" class="login-card">
      <el-form label-position="top" @submit.prevent="handleLogin">
        <el-form-item label="账号">
          <el-input v-model="loginForm.account" placeholder="管理员邮箱或手机号" />
        </el-form-item>
        <el-form-item label="密码">
          <el-input v-model="loginForm.password" type="password" show-password />
        </el-form-item>
        <el-form-item label="账号类型">
          <el-switch
            v-model="loginForm.isEmail"
            inline-prompt
            active-text="邮箱"
            inactive-text="手机"
          />
        </el-form-item>
        <el-button type="primary" :loading="authLoading" @click="handleLogin">
          登录后台
        </el-button>
      </el-form>
    </el-card>

    <template v-else>
      <div class="toolbar">
        <el-input
          v-model="search"
          placeholder="搜索用户、闹钟标题或 client_uuid"
          clearable
          @keyup.enter="handleSearch"
        />
        <el-button type="primary" :loading="activeTabLoading" @click="handleSearch">搜索</el-button>
      </div>

      <el-tabs v-model="activeTab" class="tabs" @tab-change="handleTabChange">
        <el-tab-pane label="闹钟" name="alarms" lazy>
          <div class="table-card">
            <el-alert v-if="tabState.alarms.error" type="error" show-icon :closable="false">
              <template #default>
                <div class="state-message">
                  <span>{{ tabState.alarms.error }}</span>
                  <el-button link type="danger" @click="retryTab('alarms')">重试</el-button>
                </div>
              </template>
            </el-alert>
            <el-skeleton v-else-if="!tabState.alarms.loaded || tabState.alarms.loading" :rows="6" animated />
            <el-empty v-else-if="alarms.length === 0" description="暂无闹钟" />
            <template v-else>
              <div class="table-scroll">
                <el-table :data="alarms" stripe>
                  <el-table-column prop="id" label="ID" width="80" />
                  <el-table-column prop="title" label="名称" min-width="150" />
                  <el-table-column label="类型" width="88">
                    <template #default="{ row }">
                      {{ alarmTypeLabel(row.type) }}
                    </template>
                  </el-table-column>
                  <el-table-column label="提醒时间" min-width="190">
                    <template #default="{ row }">
                      {{ formatAlarmTime(row) }}
                    </template>
                  </el-table-column>
                  <el-table-column label="周期" min-width="150">
                    <template #default="{ row }">
                      {{ formatAlarmCycle(row) }}
                    </template>
                  </el-table-column>
                  <el-table-column label="方式 / 提前" min-width="160">
                    <template #default="{ row }">
                      <div class="meta-tags">
                        <el-tag size="small" :type="row.alertPolicy === 1 ? 'info' : 'warning'">
                          {{ row.alertPolicy === 1 ? "轻提醒" : "强提醒" }}
                        </el-tag>
                        <el-tag v-if="row.advanceNotifyDays" size="small" type="success">
                          {{ formatAdvanceDays(row.advanceNotifyDays) }}
                        </el-tag>
                      </div>
                    </template>
                  </el-table-column>
                  <el-table-column prop="note" label="备注" min-width="140" show-overflow-tooltip>
                    <template #default="{ row }">
                      {{ row.note || "-" }}
                    </template>
                  </el-table-column>
                  <el-table-column label="启用" width="84">
                    <template #default="{ row }">
                      <el-switch
                        :model-value="Boolean(row.enabled)"
                        :disabled="row.status !== 0"
                        @change="(val) => handleToggleAlarmEnabled(row, Boolean(val))"
                      />
                    </template>
                  </el-table-column>
                  <el-table-column label="状态" width="88">
                    <template #default="{ row }">
                      <el-tag :type="row.status === 0 ? 'success' : 'danger'">
                        {{ alarmStatusLabel(row.status) }}
                      </el-tag>
                    </template>
                  </el-table-column>
                  <el-table-column label="更新时间" width="170">
                    <template #default="{ row }">
                      {{ formatDateTime(row.updatedAt) }}
                    </template>
                  </el-table-column>
                  <el-table-column label="操作" width="150" fixed="right">
                    <template #default="{ row }">
                      <div class="row-actions">
                        <el-button size="small" type="primary" plain @click="openEditAlarmDialog(row)">
                          编辑
                        </el-button>
                        <el-popconfirm title="确认软删除这条闹钟吗？" @confirm="handleDeleteAlarm(row)">
                          <template #reference>
                            <el-button type="danger" size="small" plain>删除</el-button>
                          </template>
                        </el-popconfirm>
                      </div>
                    </template>
                  </el-table-column>
                </el-table>
              </div>
              <div class="pager">
                <el-pagination
                  background
                  layout="total, sizes, prev, pager, next, jumper"
                  :total="totals.alarms"
                  :current-page="paging.alarms.page"
                  :page-size="paging.alarms.pageSize"
                  :page-sizes="pageSizeOptions"
                  @current-change="(page) => handleTabPageChange('alarms', page)"
                  @size-change="(size) => handleTabSizeChange('alarms', size)"
                />
              </div>
            </template>
          </div>
        </el-tab-pane>

        <el-tab-pane label="用户" name="users" lazy>
          <div class="table-card">
            <el-alert v-if="tabState.users.error" type="error" show-icon :closable="false">
              <template #default>
                <div class="state-message">
                  <span>{{ tabState.users.error }}</span>
                  <el-button link type="danger" @click="retryTab('users')">重试</el-button>
                </div>
              </template>
            </el-alert>
            <el-skeleton v-else-if="!tabState.users.loaded || tabState.users.loading" :rows="6" animated />
            <el-empty v-else-if="users.length === 0" description="暂无用户" />
            <template v-else>
              <div class="table-scroll">
                <el-table :data="users" stripe>
                  <el-table-column prop="id" label="ID" width="90" />
                  <el-table-column prop="phone" label="手机号" min-width="140" />
                  <el-table-column prop="email" label="邮箱" min-width="180" />
                  <el-table-column prop="nickname" label="昵称" min-width="140" />
                  <el-table-column prop="role" label="角色" width="100" />
                  <el-table-column prop="status" label="状态" width="100">
                    <template #default="{ row }">
                      <el-tag :type="row.status === 0 ? 'success' : 'danger'">
                        {{ userStatusLabel(row.status) }}
                      </el-tag>
                    </template>
                  </el-table-column>
                  <el-table-column label="操作" width="140">
                    <template #default="{ row }">
                      <el-button size="small" @click="handleUserToggle(row)">
                        {{ row.status === 0 ? "禁用" : "启用" }}
                      </el-button>
                    </template>
                  </el-table-column>
                </el-table>
              </div>
              <div class="pager">
                <el-pagination
                  background
                  layout="total, sizes, prev, pager, next, jumper"
                  :total="totals.users"
                  :current-page="paging.users.page"
                  :page-size="paging.users.pageSize"
                  :page-sizes="pageSizeOptions"
                  @current-change="(page) => handleTabPageChange('users', page)"
                  @size-change="(size) => handleTabSizeChange('users', size)"
                />
              </div>
            </template>
          </div>
        </el-tab-pane>

        <el-tab-pane label="提醒日志" name="logs" lazy>
          <div class="table-card">
            <el-alert v-if="tabState.logs.error" type="error" show-icon :closable="false">
              <template #default>
                <div class="state-message">
                  <span>{{ tabState.logs.error }}</span>
                  <el-button link type="danger" @click="retryTab('logs')">重试</el-button>
                </div>
              </template>
            </el-alert>
            <el-skeleton v-else-if="!tabState.logs.loaded || tabState.logs.loading" :rows="6" animated />
            <el-empty v-else-if="logs.length === 0" description="暂无提醒日志" />
            <template v-else>
              <div class="table-scroll">
                <el-table :data="logs" stripe>
                  <el-table-column prop="id" label="ID" width="90" />
                  <el-table-column prop="alarmId" label="闹钟 ID" width="100" />
                  <el-table-column prop="userId" label="用户 ID" width="100" />
                  <el-table-column label="动作" width="120">
                    <template #default="{ row }">
                      {{ alarmActionLabel(row.action) }}
                    </template>
                  </el-table-column>
                  <el-table-column prop="deviceId" label="设备 ID" min-width="220" />
                  <el-table-column prop="logHash" label="日志哈希" min-width="280" />
                  <el-table-column label="触发时间" width="180">
                    <template #default="{ row }">
                      {{ formatDateTime(row.firedAt) }}
                    </template>
                  </el-table-column>
                </el-table>
              </div>
              <div class="pager">
                <el-pagination
                  background
                  layout="total, sizes, prev, pager, next, jumper"
                  :total="totals.logs"
                  :current-page="paging.logs.page"
                  :page-size="paging.logs.pageSize"
                  :page-sizes="pageSizeOptions"
                  @current-change="(page) => handleTabPageChange('logs', page)"
                  @size-change="(size) => handleTabSizeChange('logs', size)"
                />
              </div>
            </template>
          </div>
        </el-tab-pane>

        <el-tab-pane label="审计日志" name="audits" lazy>
          <div class="table-card">
            <el-alert v-if="tabState.audits.error" type="error" show-icon :closable="false">
              <template #default>
                <div class="state-message">
                  <span>{{ tabState.audits.error }}</span>
                  <el-button link type="danger" @click="retryTab('audits')">重试</el-button>
                </div>
              </template>
            </el-alert>
            <el-skeleton v-else-if="!tabState.audits.loaded || tabState.audits.loading" :rows="6" animated />
            <el-empty v-else-if="audits.length === 0" description="暂无审计日志" />
            <template v-else>
              <div class="table-scroll">
                <el-table :data="audits" stripe>
                  <el-table-column prop="id" label="ID" width="90" />
                  <el-table-column prop="adminUserId" label="管理员 ID" width="100" />
                  <el-table-column prop="action" label="动作" width="180" />
                  <el-table-column prop="targetType" label="目标类型" width="120" />
                  <el-table-column prop="targetId" label="目标 ID" width="120" />
                  <el-table-column prop="ipAddress" label="IP 地址" width="160" />
                  <el-table-column label="记录时间" width="180">
                    <template #default="{ row }">
                      {{ formatDateTime(row.createdAt) }}
                    </template>
                  </el-table-column>
                </el-table>
              </div>
              <div class="pager">
                <el-pagination
                  background
                  layout="total, sizes, prev, pager, next, jumper"
                  :total="totals.audits"
                  :current-page="paging.audits.page"
                  :page-size="paging.audits.pageSize"
                  :page-sizes="pageSizeOptions"
                  @current-change="(page) => handleTabPageChange('audits', page)"
                  @size-change="(size) => handleTabSizeChange('audits', size)"
                />
              </div>
            </template>
          </div>
        </el-tab-pane>
      </el-tabs>

      <el-dialog
        v-model="alarmDialogVisible"
        :title="editingAlarmId === null ? '新建提醒' : `编辑提醒 #${editingAlarmId}`"
        width="560px"
        destroy-on-close
      >
        <el-form label-width="96px">
          <el-form-item v-if="editingAlarmId === null && users.length > 0" label="所属用户">
            <el-select v-model="alarmForm.userId" placeholder="默认当前登录账号" style="width: 100%">
              <el-option
                v-for="u in users"
                :key="u.id"
                :label="`#${u.id} ${u.nickname || u.email || u.phone || '用户'}`"
                :value="u.id"
              />
            </el-select>
          </el-form-item>

          <el-form-item label="提醒名称" required>
            <el-input v-model="alarmForm.title" maxlength="128" placeholder="例如：元旦订蛋糕、还平安白条" />
          </el-form-item>

          <el-form-item label="提醒类型">
            <el-radio-group v-model="alarmForm.type">
              <el-radio-button :value="1">单次</el-radio-button>
              <el-radio-button :value="3">每周</el-radio-button>
              <el-radio-button :value="4">每月</el-radio-button>
              <el-radio-button :value="5">纪念日</el-radio-button>
              <el-radio-button :value="2">倒计时</el-radio-button>
            </el-radio-group>
          </el-form-item>

          <el-form-item v-if="alarmForm.type !== 2" label="触发时间" required>
            <el-date-picker
              v-model="alarmForm.triggerDateTime"
              type="datetime"
              format="YYYY-MM-DD HH:mm"
              placeholder="选择日期与时间"
              style="width: 100%"
            />
          </el-form-item>

          <el-form-item v-else label="倒计时时长">
            <div class="duration-row">
              <el-input-number v-model="alarmForm.durationHours" :min="0" :max="99" controls-position="right" />
              <span>时</span>
              <el-input-number v-model="alarmForm.durationMinutes" :min="0" :max="59" controls-position="right" />
              <span>分</span>
              <el-input-number v-model="alarmForm.durationSeconds" :min="0" :max="59" controls-position="right" />
              <span>秒</span>
            </div>
          </el-form-item>

          <template v-if="alarmForm.type === 3">
            <el-form-item label="法定工作日">
              <el-switch v-model="alarmForm.workdayCn" />
            </el-form-item>
            <el-form-item v-if="!alarmForm.workdayCn" label="重复星期">
              <el-checkbox-group v-model="alarmForm.weekdayBitsList">
                <el-checkbox v-for="d in weekdayOptions" :key="d.bit" :value="d.bit">
                  {{ d.label }}
                </el-checkbox>
              </el-checkbox-group>
            </el-form-item>
          </template>

          <template v-if="alarmForm.type === 4">
            <el-form-item label="每月日期">
              <el-input-number v-model="alarmForm.monthDay" :min="1" :max="31" />
              <span class="field-hint">日</span>
            </el-form-item>
            <el-form-item label="间隔月数">
              <el-input-number v-model="alarmForm.intervalMonths" :min="1" :max="24" />
              <span class="field-hint">个月</span>
            </el-form-item>
          </template>

          <template v-if="alarmForm.type === 5">
            <el-form-item label="历法">
              <el-radio-group v-model="alarmForm.anniversaryCalendar">
                <el-radio-button :value="0">公历</el-radio-button>
                <el-radio-button :value="1">农历</el-radio-button>
              </el-radio-group>
            </el-form-item>
            <el-form-item label="间隔年数">
              <el-input-number v-model="alarmForm.intervalYears" :min="1" :max="20" />
              <span class="field-hint">年</span>
            </el-form-item>
          </template>

          <el-form-item v-if="supportsAdvanceNotify" label="提前提醒">
            <el-checkbox-group v-model="alarmForm.advanceDays">
              <el-checkbox v-for="opt in advanceDayOptions" :key="opt.value" :value="opt.value">
                {{ opt.label }}
              </el-checkbox>
            </el-checkbox-group>
          </el-form-item>

          <el-form-item label="提醒方式">
            <el-radio-group v-model="alarmForm.alertPolicy">
              <el-radio-button :value="0">强提醒（全屏响铃）</el-radio-button>
              <el-radio-button :value="1">轻提醒（通知横幅）</el-radio-button>
            </el-radio-group>
          </el-form-item>

          <el-form-item label="响铃细节">
            <div class="inline-switches">
              <el-checkbox v-model="alarmForm.vibrate">震动</el-checkbox>
              <el-checkbox v-if="alarmForm.alertPolicy === 0" v-model="alarmForm.volumeFade">
                音量渐强（15 秒）
              </el-checkbox>
              <el-checkbox v-model="alarmForm.enabled">启用</el-checkbox>
            </div>
          </el-form-item>

          <el-form-item label="贪睡时长">
            <el-radio-group v-model="alarmForm.snoozeMinutes">
              <el-radio-button v-for="opt in snoozeOptions" :key="opt.value" :value="opt.value">
                {{ opt.label }}
              </el-radio-button>
            </el-radio-group>
          </el-form-item>

          <el-form-item label="备注">
            <el-input
              v-model="alarmForm.note"
              type="textarea"
              :rows="3"
              placeholder="响铃时会在手机全屏页和通知中直接显示备注"
            />
          </el-form-item>
        </el-form>

        <template #footer>
          <el-button @click="alarmDialogVisible = false">取消</el-button>
          <el-button type="primary" :loading="alarmDialogSaving" @click="handleSaveAlarm">
            {{ editingAlarmId === null ? "创建提醒" : "保存修改" }}
          </el-button>
        </template>
      </el-dialog>
    </template>
  </div>
</template>

<style scoped>
.page-shell {
  min-height: 100vh;
  padding: 32px;
  background:
    radial-gradient(circle at top left, rgba(66, 153, 225, 0.18), transparent 32%),
    linear-gradient(180deg, #f6fbff 0%, #eef4fb 100%);
  color: #17324d;
}

.hero {
  display: flex;
  justify-content: space-between;
  gap: 24px;
  align-items: flex-start;
  margin-bottom: 24px;
}

.hero-actions {
  display: flex;
  gap: 10px;
  align-items: center;
}

.eyebrow {
  margin: 0 0 8px;
  font-size: 12px;
  letter-spacing: 0.16em;
  text-transform: uppercase;
  color: #4a90c6;
}

h1 {
  margin: 0 0 8px;
  font-size: 32px;
}

.subtitle {
  margin: 0;
  max-width: 720px;
  color: #5d7995;
}

.login-card {
  max-width: 420px;
}

.toolbar {
  display: flex;
  gap: 12px;
  margin-bottom: 16px;
}

.table-card {
  display: flex;
  flex-direction: column;
  gap: 16px;
}

.table-scroll {
  max-width: 100%;
  overflow-x: auto;
  -webkit-overflow-scrolling: touch;
  border-radius: 16px;
}

.table-scroll :deep(.el-table) {
  min-width: 980px;
}

.meta-tags,
.row-actions,
.inline-switches,
.duration-row {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
}

.field-hint {
  margin-left: 8px;
  color: #5d7995;
}

.state-message {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 16px;
  width: 100%;
}

.pager {
  display: flex;
  justify-content: flex-end;
}

.tabs :deep(.el-card),
.tabs :deep(.el-table),
.tabs :deep(.el-pagination.is-background .btn-next),
.tabs :deep(.el-pagination.is-background .btn-prev),
.tabs :deep(.el-pagination.is-background .el-pager li) {
  border-radius: 16px;
}

@media (max-width: 900px) {
  .page-shell {
    padding: 20px;
  }

  .hero,
  .toolbar {
    flex-direction: column;
  }

  .pager {
    justify-content: flex-start;
    overflow-x: auto;
  }
}

@media (max-width: 600px) {
  .page-shell {
    padding: 12px;
  }

  h1 {
    font-size: 24px;
  }

  .toolbar {
    gap: 8px;
  }

  .toolbar .el-input,
  .toolbar .el-button {
    width: 100%;
  }

  .table-card {
    gap: 12px;
  }

  .pager :deep(.el-pagination) {
    min-width: 620px;
  }
}
</style>
