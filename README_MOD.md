# 小企鹅调教版（Fcitx5 for Android Mod）

基于官方 [`fcitx5-android`](https://github.com/fcitx5-android/fcitx5-android) 二次定制，专注降低手机端全拼误触率，采用独立包名 `org.fcitx.fcitx5.android.mod`，可与官方版共存且**直接兼容官方 `plugin.rime` 插件**。

## 核心特性

1. **26 键中文全拼动态隐形热区（仿 Gboard 思路）**
   - 内置基于雾凇拼音 `8105.dict.yaml` 语料提取的 416 个标准全拼合法音节 Trie 与词频表；
   - 实时根据当前拼音前缀，以二维贝叶斯空间 + 语言概率模型平滑扩张合法高概率后继键热区（如 `z→h`、`zhon→g`、`womrn→women`、`nihsp→nihao`、句首排除 `i/u/v`）；
   - 内置中心安全死区（保留简拼与刻意单点）、Backspace 退避（防循环误纠）、乐观本地缓冲（快打 0 延迟），以及英文态 / Rime 英文模式 / 大写 / 密码 / 邮箱 / 网址 / `v`/`u`/`/` 模式自动退避；
   - 设置入口：`虚拟键盘 → 26 键拼音动态隐形热区` / `动态热区纠偏强度（默认 60%）`。

2. **18 键 / 14 键双键布局（路线 A：盲点归并 + 左右轻划精确锁字）**
   - **18 键（全拼推荐）**：`Q | WE | RT | Y | U | IO | P` / `A | SD | FG | H | JK | L` / `Z | XC | V | BN | M`（与万象 18 键映射完全一致）；
   - **14 键（超大按键）**：`QW | ER | TY | UI | OP` / `AS | DF | GH | JK | L` / `ZX | CV | BN | M`（单键宽达屏宽 20%，与讯飞/万象 14 键一致）；
   - **手势**：轻点发送合并代表键交给 Rime 整句消歧，**左右轻划精确输入左/右字母**，上下划保留数字/标点，长按弹出精确字母与符号菜单；
   - **快捷切换**：长按左下角 `?123` 可随时在 `26键 / 18键 / 14键` 间切换；切到英文态或密码/邮箱/网址框时自动回退 26 键。

3. **独立包与一键迁移**
   - 直接加载已安装的官方 `org.fcitx.fcitx5.android.plugin.rime`；
   - 支持直接导入官方版导出的备份包（自动迁移偏好设置与 `data/rime/` 目录）。

## 雾凇拼音 18/14 键配置方式

1. 从 Release 下载 `rime-ice-dualkey-configs.zip`（或查看仓库 `rime-configs/` 目录）；
2. 将 `rime_ice_18.schema.yaml`、`rime_ice_14.schema.yaml` 放入 `/Android/data/org.fcitx.fcitx5.android.mod/files/data/rime/`，并将 `default.custom.yaml` 中的 `schema_list` 合并到你的 `default.custom.yaml`；
3. **强烈建议**：下载开源八元语法模型 `wanxiang-lts-zh-hans.gram` 放到同一目录，并取消 `rime_ice_18.schema.yaml` / `rime_ice_14.schema.yaml` 中 `grammar:` 段的注释；
4. 在「中州韵」设置里点击 **重新部署**，切换到对应方案即可。
