# 枕书（Zhenshu）本机个人书库同步服务 (`yueye-server` 1.1.0)

零 CGO、纯 Go SQLite (WAL) 的本机个人书库只读扫描与跨端同步服务。书籍原文件全部留在用户个人电脑（例如 Google Drive 桌面版镜像目录），不上传任何第三方服务器。

## 快速开始（Windows）

在仓库的 `server/` 目录执行以下命令。首次从源码构建需要 Go 1.24 或更高版本。

```powershell
go build -o yueye-server.exe ./cmd/yueye-server
```

1. **初始化管理员账号与书库目录**：
   ```powershell
   .\yueye-server.exe init-admin `
     --username admin `
     --password "your-strong-password" `
     --library "D:\YueyeBooks" `
     --config ".\config.json"
   ```
2. **启动服务**（或双击 `start-yueye-server.bat`）：
   ```powershell
   .\yueye-server.exe serve --config ".\config.json"
   ```
   启动时会自动打印本机、局域网 Wi-Fi (`192.168.x.x`) 以及 Tailscale (`100.x.y.z`，如有) 直连地址。
3. **常用运维命令**：
   - 手动立即重扫：`.\yueye-server.exe rescan --config .\config.json`
   - 生成多账户邀请码：`.\yueye-server.exe create-invite --subdir family --max-uses 3 --expires-hours 168 --config .\config.json`
   - 重置密码：`.\yueye-server.exe reset-password --username admin --password "new-pass" --config .\config.json`
