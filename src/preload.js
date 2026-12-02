const { contextBridge, ipcRenderer } = require('electron');

contextBridge.exposeInMainWorld('api', {
  // 메인 창
  setAlwaysOnTop: (v) => ipcRenderer.invoke('set-always-on-top', v),
  enterMini: () => ipcRenderer.send('enter-mini'),
  minimize: () => ipcRenderer.send('window-minimize'),
  close: () => ipcRenderer.send('window-close'),
  notify: (title, body) => ipcRenderer.send('notify', { title, body }),
  sendState: (state) => ipcRenderer.send('timer-state', state),
  onCommand: (cb) => ipcRenderer.on('command', (_e, cmd) => cb(cmd)),
  // 코너 위젯
  onWidgetState: (cb) => ipcRenderer.on('widget-state', (_e, s) => cb(s)),
  widgetCommand: (cmd) => ipcRenderer.send('widget-command', cmd),
});
