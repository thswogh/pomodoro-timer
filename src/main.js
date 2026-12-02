const {
  app,
  BrowserWindow,
  Tray,
  Menu,
  ipcMain,
  nativeImage,
  Notification,
  screen,
} = require('electron');
const path = require('path');

const APP_ID = 'com.pomodoro.timer';
const MAIN_SIZE = { width: 380, height: 780 };
const WIDGET_SIZE = { width: 160, height: 190 };
const WIDGET_MARGIN = 6;
const ICON_PATH = path.join(__dirname, '..', 'assets', 'icon.png');
const PRELOAD = path.join(__dirname, 'preload.js');
const IS_MAC = process.platform === 'darwin';

let win = null;
let widget = null;
let tray = null;
let quitting = false;
let manualMini = false; // 사용자가 직접 위젯 모드로 전환했는지
let trayHintShown = false;
let lastState = { running: false, pinned: false, active: false };
let lastWidgetState = null;

app.setAppUserModelId(APP_ID);

if (!app.requestSingleInstanceLock()) {
  app.quit();
} else {
  app.on('second-instance', showWindow);
  // macOS: Dock 아이콘을 누르면 창 다시 열기
  app.on('activate', showWindow);
  app.whenReady().then(() => {
    createWindow();
    createWidget();
    createTray();
    screen.on('display-metrics-changed', positionWidget);
    screen.on('display-added', positionWidget);
    screen.on('display-removed', positionWidget);
  });
}

app.on('before-quit', () => {
  quitting = true;
});

// 트레이에 남아 있으므로 창이 모두 닫혀도 종료하지 않음
app.on('window-all-closed', () => {});

// ---------- 메인 창 ----------
function createWindow() {
  win = new BrowserWindow({
    ...MAIN_SIZE,
    frame: false,
    resizable: false,
    maximizable: false,
    fullscreenable: false,
    backgroundColor: '#151618',
    title: '뽀모도로',
    icon: ICON_PATH,
    show: false,
    webPreferences: {
      preload: PRELOAD,
      contextIsolation: true,
      nodeIntegration: false,
      backgroundThrottling: false,
    },
  });

  win.loadFile(path.join(__dirname, 'renderer', 'index.html'));
  win.once('ready-to-show', () => win.show());

  win.on('close', (e) => {
    if (quitting) return;
    e.preventDefault();
    win.hide();
    if (!trayHintShown && !lastState.active && Notification.isSupported()) {
      trayHintShown = true;
      new Notification({
        title: IS_MAC ? '뽀모도로가 메뉴 막대에서 실행 중이에요' : '뽀모도로가 트레이에서 실행 중이에요',
        body: IS_MAC
          ? '화면 위쪽 메뉴 막대의 타이머 아이콘이나 Dock 아이콘을 눌러 다시 열 수 있어요.'
          : '작업 표시줄 오른쪽의 토마토 아이콘을 눌러 다시 열 수 있어요.',
        icon: ICON_PATH,
        silent: true,
      }).show();
    }
  });

  for (const ev of ['minimize', 'hide']) win.on(ev, updateWidgetVisibility);
  for (const ev of ['restore', 'show']) {
    win.on(ev, () => {
      manualMini = false;
      updateWidgetVisibility();
    });
  }
}

function showWindow() {
  if (!win) return;
  manualMini = false;
  if (win.isMinimized()) win.restore();
  win.show();
  win.focus();
  updateWidgetVisibility();
}

function toggleWindow() {
  if (!win) return;
  if (win.isVisible() && !win.isMinimized()) win.hide();
  else showWindow();
}

function sendCommand(cmd) {
  if (win) win.webContents.send('command', cmd);
}

// ---------- 코너 위젯 ----------
function createWidget() {
  widget = new BrowserWindow({
    ...WIDGET_SIZE,
    frame: false,
    transparent: true,
    backgroundColor: '#00000000',
    hasShadow: false,
    resizable: false,
    movable: false,
    minimizable: false,
    maximizable: false,
    fullscreenable: false,
    skipTaskbar: true,
    focusable: false,
    alwaysOnTop: true,
    show: false,
    title: '뽀모도로 위젯',
    webPreferences: {
      preload: PRELOAD,
      contextIsolation: true,
      nodeIntegration: false,
      backgroundThrottling: false,
    },
  });
  widget.setAlwaysOnTop(true, 'screen-saver');
  widget.setVisibleOnAllWorkspaces(true, { visibleOnFullScreen: true });
  widget.loadFile(path.join(__dirname, 'renderer', 'widget.html'));
  widget.webContents.on('did-finish-load', () => {
    if (lastWidgetState) widget.webContents.send('widget-state', lastWidgetState);
  });
  positionWidget();
}

// 주 모니터 작업 영역(작업 표시줄 제외)의 오른쪽 아래 모서리
function positionWidget() {
  if (!widget) return;
  const wa = screen.getPrimaryDisplay().workArea;
  widget.setBounds({
    x: wa.x + wa.width - WIDGET_SIZE.width - WIDGET_MARGIN,
    y: wa.y + wa.height - WIDGET_SIZE.height - WIDGET_MARGIN,
    ...WIDGET_SIZE,
  });
}

function updateWidgetVisibility() {
  if (!widget || !win) return;
  const mainAway = !win.isVisible() || win.isMinimized();
  const want = mainAway && (manualMini || lastState.active);
  if (want && !widget.isVisible()) {
    positionWidget();
    widget.showInactive();
    widget.setAlwaysOnTop(true, 'screen-saver');
  } else if (!want && widget.isVisible()) {
    widget.hide();
  }
}

// ---------- 트레이 ----------
function createTray() {
  const img = nativeImage.createFromPath(ICON_PATH).resize({ width: IS_MAC ? 18 : 16, height: IS_MAC ? 18 : 16 });
  tray = new Tray(img);
  tray.setToolTip('뽀모도로');
  tray.on('click', toggleWindow);
  updateTrayMenu();
}

function updateTrayMenu() {
  if (!tray) return;
  const menu = Menu.buildFromTemplate([
    { label: '열기', click: showWindow },
    { type: 'separator' },
    { label: lastState.running ? '일시정지' : '시작', click: () => sendCommand('toggle') },
    { label: '리셋', click: () => sendCommand('reset') },
    { label: '건너뛰기', click: () => sendCommand('skip') },
    { type: 'separator' },
    {
      label: '항상 위에 표시',
      type: 'checkbox',
      checked: lastState.pinned,
      click: () => sendCommand('toggle-pin'),
    },
    { type: 'separator' },
    {
      label: '종료',
      click: () => {
        quitting = true;
        app.quit();
      },
    },
  ]);
  tray.setContextMenu(menu);
}

// ---------- IPC ----------
ipcMain.on('timer-state', (_e, state) => {
  if (tray) {
    tray.setToolTip(state.tooltip || '뽀모도로');
    if (state.icon) {
      let img = nativeImage.createFromDataURL(state.icon);
      // macOS 메뉴 막대는 16pt 크기 → 32px 이미지를 레티나(2x)로 사용
      if (IS_MAC) img = nativeImage.createFromBuffer(img.toPNG(), { scaleFactor: 2 });
      if (!img.isEmpty()) tray.setImage(img);
    }
    // macOS: 메뉴 막대 아이콘 옆에 남은 시간 표시
    if (IS_MAC) tray.setTitle(state.active && state.widget ? ` ${state.widget.text}` : '');
  }
  const menuChanged = state.running !== lastState.running || state.pinned !== lastState.pinned;
  lastState = { running: state.running, pinned: state.pinned, active: state.active };
  if (menuChanged) updateTrayMenu();

  lastWidgetState = state.widget;
  if (widget && !widget.isDestroyed()) widget.webContents.send('widget-state', state.widget);
  updateWidgetVisibility();
});

ipcMain.on('widget-command', (_e, cmd) => {
  if (cmd === 'open') showWindow();
  else if (['toggle', 'reset', 'skip'].includes(cmd)) sendCommand(cmd);
});

ipcMain.on('enter-mini', () => {
  manualMini = true;
  win.hide();
  updateWidgetVisibility();
});

ipcMain.on('notify', (_e, { title, body }) => {
  if (!Notification.isSupported()) return;
  const n = new Notification({ title, body, icon: ICON_PATH, silent: true });
  n.on('click', showWindow);
  n.show();
});

ipcMain.handle('set-always-on-top', (_e, value) => {
  win.setAlwaysOnTop(!!value, 'floating');
  return win.isAlwaysOnTop();
});

ipcMain.on('window-minimize', () => win && win.minimize());
ipcMain.on('window-close', () => win && win.close());
