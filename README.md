# 即視翻譯（MyTransfer）

Android 相機翻譯 App：對準英文或日文，即時在畫面上顯示繁體中文翻譯，也可以翻譯相簿裡的圖片。

- 文字辨識與翻譯都在手機上執行（ML Kit），首次翻譯需連線下載語言模型
- 翻譯結果以 OpenCC 詞庫轉為台灣正體與台灣用語
- 需要 Android 7.0 以上

## 下載

到 [Releases](https://github.com/jimmy0933/my-transfer/releases/latest) 下載最新的 APK。

## 開發

需要 JDK 17 與 Android SDK 34。

```sh
cd CameraTranslator
./gradlew testDebugUnitTest lintDebug
./gradlew assembleDebug
```

## 發布

`CameraTranslator/` 有變更並推到 `master` 時，`.github/workflows/release.yml` 會測試、簽章並發布新的 Release。
需要的 Actions Secrets：`KEYSTORE_BASE64`、`KEYSTORE_PASSWORD`、`KEY_ALIAS`、`KEY_PASSWORD`。

## 第三方資料

`CameraTranslator/app/src/main/assets/opencc/` 的詞庫來自 [OpenCC](https://github.com/BYVoid/OpenCC)，採 Apache License 2.0。
