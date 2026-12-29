<div align="center">
<a href="./UPGRADE.ru.md">Русский</a> | <a href="./README.ko_KR.md">한국어</a> | <a href="./README.de_DE.md">Deutsch</a> | <a href="./README.zh_CN.md">简体中文</a> | <a href="./README.pt_BR.md">Português (Brasil)</a>
</div>

# Termora

This fork of **Termora** targets Windows and Linux x86-64. [Read the upgrade and recovery instructions](UPGRADE.ru.md) before opening your existing profile. Cloud sync, telemetry and automatic update checks are disabled.

<div align="center">
  <img src="docs/readme.png" alt="Readme" />
</div>

Termora is developed using [**Kotlin/JVM**](https://kotlinlang.org/) and partially implements the [**XTerm control sequence protocol**](https://invisible-island.net/xterm/ctlseqs/ctlseqs.html). Its long-term goal is to achieve **full platform support** (including Android, iOS, and iPadOS) via [**Kotlin Multiplatform**](https://kotlinlang.org/docs/multiplatform.html).



## ✨ Features

- 🧬 Cross-platform support
- 🔐 Built-in key manager
- 🖼️ X11 forwarding
- 🧑‍💻 SSH-Agent integration
- 💻 System information display
- 📁 GUI-based SFTP file management
- 📊 Nvidia GPU usage monitoring
- ⚡ Quick command shortcuts


## 🚀 File Transfer

- Direct transfers between server A ↔ B
- Recursive folder support
- Up to **6 concurrent transfer tasks**

<div align="center">
  <img src="docs/transfer.png" alt="Transfer" />
</div>



## 📝 File Editing

- Auto-upload after editing and saving
- Rename files and folders
- Visual permission editing
- Create new files and folders

<div align="center">
  <img src="docs/transfer-edit.png" alt="Transfer Edit" />
</div>

## 💻 Hosts

- Tree-like hierarchical structure, similar to folders
- Assign tags to individual hosts
- Import hosts from other tools
- Open with the transfer tool

<div align="center">
  <img src="docs/host.png" alt="Transfer Edit" />
</div>

## 🧩 Plugins

- 🌍 Geo: Display geolocation of hosts
- 🗂️ WebDAV: Connect to WebDAV storage
- 📝 Editor: Built-in SFTP file editor
- 📡 SMB:  Connect to [SMB](https://en.wikipedia.org/wiki/Server_Message_Block)
- ☁️ S3: Connect to S3 object storage
- ☁️ Huawei OBS: Connect to Huawei Cloud OBS
- ☁️ Tencent COS: Connect to Tencent Cloud COS
- ☁️ Alibaba OSS: Connect to Alibaba Cloud OSS
- 👉 [View all plugins...](https://www.termora.app/plugins)




## 📦 Download

[Fork releases](https://github.com/ZolKush/termora/releases) include the Windows installer and Linux AppImage and tar.gz packages. Only the migration plugin is bundled.

## 🛠️ Development

Use JBR SDK 25. Run `./gradlew build` for all modules or `./gradlew build -Pintegration` with Docker for S3. Packaging uses `:dist` with the tools pinned in [prepare-ci.ps1](packaging/prepare-ci.ps1).

- Run locally: `./gradlew :run`


## 📄 License

This software is distributed under a dual-license model. You may choose one of the following options:

- **AGPL-3.0**: Use, distribute, and modify the software under the terms of the [AGPL-3.0](https://opensource.org/license/agpl-v3).
- **Proprietary License**: For closed-source or proprietary use, please contact the author to obtain a commercial license.
