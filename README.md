# QingcheNG

> Android ARM64 面具：3.x/4.x 走内核注入，5.x/6.x 走 LKM。官方站点与发行仓库。

## 下载与官网

- 官网（GitHub Pages）：<https://qingcheng-qc.github.io/qingcheng-mask/>
- Gitee Pages（待启用）：<https://z20121226.gitee.io/qingcheng-mask/>
- Gitee Releases：<https://gitee.com/z20121226/qingcheng-mask/releases>
- GitHub Releases：<https://github.com/QingcheNG-qc/qingcheng-mask/releases>

最新版本：**v1.0.46（10046）**

每个版本提供 4 个 APK（arm64-v8a / armeabi-v7a / universal / x86_64）和 `SHA256SUMS.txt`，下载后请先校验。

## 内核支持

| 内核 | 路线 |
| --- | --- |
| 3.x / 4.x | kpimg + kptools 内核注入（boot / init_boot） |
| 5.x / 6.x | KernelSU-Next LKM（按 KMI 匹配 kernelsu.ko） |

## 注意

- 当前 APK 为测试构建，使用 debug 签名回退，正式发布前会更换签名。
- 未在所有机型上真机验证；不承诺绝对安全，也不承诺不会变砖。
- 刷机前务必备份 boot 分区，并确认自己能够通过 fastboot 恢复。
- 详细风险与更新日志见官网。

## 历史

旧版项目说明保留在 [README-legacy.md](README-legacy.md)。
