# openScale（個人 fork）

繁體中文（主要維護版本）｜[English](README.en.md)

本專案 fork 自 [oliexdev/openScale](https://github.com/oliexdev/openScale)，感謝上游開發者與貢獻者。本 fork 的功能、發行版本及問題回報與上游分開。

> [!IMPORTANT]
> 本 fork 規劃只提供 Android **debug APK**，不會上架 Google Play 或 Apple App Store。上游的商店版本與發行檔不是本 fork 的版本。
>
> Debug 版套件名稱為 `com.health.openscale.debug`，會與上游正式版分開安裝，**不會自動共用資料**。測試前請先備份既有紀錄。Debug 版可能讓已授權的電腦讀取應用程式資料；只在可信任的電腦啟用 USB 偵錯，測試後請關閉。

## 簡介

openScale 是開放原始碼的體重與身體數據紀錄工具，可顯示圖表、連接多款藍牙體脂計，不需要建立帳號，也可自行選擇顯示的量測項目。

## 藍牙裝置支援

本 fork 的體脂計支援以[本專案的裝置處理器註冊表](android_app/app/src/main/java/com/health/openscale/core/bluetooth/ScaleFactory.kt)及各處理器的 `models` 宣告為準；[裝置辨識測試目錄](android_app/app/src/test/java/com/health/openscale/core/bluetooth/ScaleCatalog.kt)提供測試案例，但不是實機驗證清單。不同型號可取得的資料不一定相同。

| 裝置 | 本 fork 狀態 |
| --- | --- |
| Bodecoder SE208（`BDR_SE208`） | 已有裝置處理器，並以實際結果封包建立[解析測試](android_app/app/src/test/java/com/health/openscale/core/bluetooth/scales/BodecoderHandlerTest.kt)。 |
| 三諾 Sinocare 體重計（廣播名稱 `Weight Scale`） | 已有僅讀取體重廣播的[處理器](android_app/app/src/main/java/com/health/openscale/core/bluetooth/scales/SinocareHandler.kt)及[封包測試](android_app/app/src/test/java/com/health/openscale/core/bluetooth/scales/SinocareHandlerTest.kt)，不代表支援三諾血糖機。 |
| 三諾 EA-19 | 曾進行原廠 App 藍牙連線觀察；openScale 協定與量測同步尚未完成或驗證。 |
| 三諾 EA-26 Pro | 曾進行原廠 App 藍牙連線觀察，當時沒有量測紀錄；openScale 同步尚未完成或驗證。 |
| U32 血壓計 | 曾以原廠 App 量測及同步；openScale 協定與量測同步尚未完成或驗證。 |
| 魚躍 GU100 | 列入後續測試；本次尚未驗證其藍牙及量測同步。 |

沒有藍牙或尚未支援的裝置，可先手動輸入量測資料。

## 量測項目

既有項目包括體重、BMI、體水分、肌肉、去脂體重、體脂、骨量、腰圍、腰臀比、腰高比、臀圍、內臟脂肪、胸圍、大腿圍、二頭肌圍、頸圍、皮脂夾、基礎代謝率、每日總消耗熱量、卡路里與自訂項目；紀錄也可加入備註。不使用的項目可停用及隱藏。

本 fork 正在擴充血壓、血糖及尿酸：

- 可選擇獨立的血壓或血糖／尿酸手動輸入類別，不會自動帶入上次體重。
- 首頁分類及各分類圖表正在開發；分類彙總會先篩選原始紀錄，再計算平均與筆數，畫面仍待實機驗證。
- 血糖單位為 mg/dL 或 mmol/L；尿酸單位為 mg/dL 或 µmol/L。血壓、血糖及尿酸數值不會自動沿用到下一筆量測。
- 藍牙儀器及 Health Connect 整合仍在開發，**尚未完成或實機驗證**。

跨程式匯入以標準單位傳輸血壓（`mm[Hg]`）、血糖及尿酸（`mg/dL`），數值須為有限正數，再依使用者設定轉換顯示。為相容舊版，輸入可不帶單位；若明確指定其他單位則會拒絕，避免錯誤解讀數值。

若舊版已有與新內建項目同名的自訂 CSV 欄位，匯出會使用 `identity:user.…` 與 `identity:builtin.…` 欄名區別。匯入舊 CSV 時若欄名無法辨識，程式會在寫入前拒絕匯入；請依錯誤訊息將欄名改成正確的識別名稱，再重新匯入。

## 其他功能

- 可調整大小的最新量測桌面小工具。
- 體重單位 kg、lb、st；目標、圖表、表格與進度追蹤。
- 依年齡、性別、身高等條件提供量測評估。
- 匯入及匯出 CSV；依文獻估算體脂、體水分及去脂體重。
- 多使用者、輔助秤重（例如嬰兒或寵物）、截肢者支援。
- 多語系及深色主題；上游翻譯狀態可參閱 [Weblate](https://hosted.weblate.org/projects/openscale/#languages)。

## 隱私與同步

應用程式沒有廣告；定位權限用於尋找藍牙體脂計，不使用藍牙時可不授權。openScale 本身不會將資料傳送到雲端。若要與外部服務同步，需要另行安裝 openScale-sync。

Health Connect 是裝置上的資料交換層，不等於 Google 雲端備份。Google Drive 加密備份規劃為第二階段，目前尚未實作。

## 問題、貢獻與贊助

一般使用問題可參閱上游 [FAQ](https://github.com/oliexdev/openScale/wiki/Frequently-Asked-Questions-(FAQ))、[Wiki](https://github.com/oliexdev/openScale/wiki)，以及[新增藍牙體脂計支援方式](https://github.com/oliexdev/openScale/wiki/How-to-support-a-new-scale)。本 fork 特有的問題請回報給本 fork 維護者，不要直接向上游回報。

若希望支持上游開發者，可使用上游 [PayPal 贊助頁面](https://www.paypal.com/cgi-bin/webscr?cmd=_s-xclick&hosted_button_id=H5KSTQA6TKTE4&source=url)或 [GitHub Sponsors](https://github.com/sponsors/oliexdev)。

## 畫面截圖

以下為專案現有截圖，新功能的畫面可能不同：

![總覽](docs/screens/1_overview.png) ![藍牙](docs/screens/2_bluetooth.png)
![圖表](docs/screens/3_chart.png) ![洞察](docs/screens/4_insights.png)
![統計](docs/screens/5_statistics.png) ![身體數據](docs/screens/6_body_metrics.png)
![表格](docs/screens/7_table.png) ![語言與主題](docs/screens/8_languages_themes.png)
![平板畫面](docs/screens/tablet.png) ![平板設定](docs/screens/tablet_settings.png)

## 授權

本專案依 GNU GPL v3 授權，完整條款與上游版權聲明請參閱 [LICENSE](LICENSE) 和 [英文文件](README.en.md)。
