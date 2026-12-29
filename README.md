# Săn vé Be

App Android tự động canh vé máy bay giá rẻ trong app **Be** và nhắn cho bạn qua Telegram.

App dùng Dịch vụ Trợ năng (Accessibility Service) để mở Be, tìm vé và đọc giá trên màn hình theo chu kỳ. App **chỉ tìm và báo**, không đặt vé hay thanh toán.

| Màn hình chính | Lịch sử giá |
|---|---|
| <img src="images/main.png" width="270" alt="Màn hình chính: đường bay, lượt tiếp theo và vé rẻ nhất từng ngày"> | <img src="images/history.png" width="270" alt="Lịch sử giá: vé rẻ nhất, biểu đồ và các lần thay đổi"> |

> Đây là dự án cá nhân, không liên quan đến Be Group. App đọc giao diện của Be nên có thể ngừng hoạt động khi Be thay đổi giao diện. Hãy tự kiểm tra điều khoản sử dụng của Be trước khi dùng.

## Tính năng

- Màn hình chính cho thấy ngay vé rẻ nhất của từng ngày bay; ngày có vé dưới ngưỡng được tô vàng.
- Kiểm tra vé theo chu kỳ (5–1440 phút, mặc định 30), hiển thị giờ và thời gian còn lại đến lượt tiếp theo.
- Mất mạng thì tạm dừng đếm giờ, có mạng trở lại thì đếm tiếp từ chỗ đang dừng.
- Đổi được ngưỡng giá và khoảng ngày bay (tối đa 14 ngày) ngay cả khi đang canh.
- Đổi được chặng bay và số hành khách bằng cách lấy từ lượt tìm gần nhất trong Be.
- Với mỗi ngày bay, nhắn ngay khi vé rẻ nhất thấp hơn ngưỡng. Chỉ báo lại khi giá giảm thêm, hoặc khi vé dưới ngưỡng biến mất rồi có lại.
- Lịch sử giá theo từng ngày bay: biểu đồ và danh sách vé mới, giảm giá, tăng giá, đổi chuyến, hết vé.
- Mặc định chỉ nhắn Telegram khi có vé. Bật **Nhắn cả khi gặp lỗi** trong **Sửa điều kiện** để nhận thêm tin khi việc kiểm tra gặp lỗi, khi hoạt động lại và khi đã qua hết các ngày cần canh.
- Tự dừng khi đã qua ngày cuối cùng cần canh.

## Yêu cầu

- Điện thoại Android 13 trở lên, đã cài và đăng nhập app Be (`xyz.be.customer`), Be hiển thị tiếng Việt. Đã thử trên Pixel 4, Android 13, Be 2.6.160.
- Nên dùng máy phụ: mỗi lượt kiểm tra sẽ chiếm màn hình một lúc, và máy phải **cắm sạc, không khóa**.
- Để build: JDK 21 và Android SDK (platform 36).
- Một bot Telegram.

## Cài đặt

### 1. Tạo bot Telegram

1. Nhắn `/newbot` cho [@BotFather](https://t.me/BotFather) và lưu lại token.
2. Mở bot vừa tạo và gửi cho nó một tin bất kỳ.
3. Mở `https://api.telegram.org/bot<TOKEN>/getUpdates` và lấy số ở `message.chat.id`. Đó là chat ID.

### 2. Cấu hình

Tạo file `local.properties` ở thư mục gốc:

```properties
sdk.dir=/đường/dẫn/tới/Android/Sdk
telegram.token=<token của bot>
telegram.chatId=<chat ID>
```

File này đã nằm trong `.gitignore`. Token được đưa vào APK lúc build, nên **đừng chia sẻ file APK**. Khi đổi token, hãy build và cài lại.

### 3. Build và cài

Bật gỡ lỗi USB trên điện thoại, cắm cáp rồi chạy:

```bash
./gradlew assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

### 4. Chuẩn bị trên điện thoại

1. Mở **Be**, vào **Vé đi lại → Máy bay**, tìm một lần chặng một chiều muốn canh, với đúng số hành khách và ngày bay gần khoảng ngày muốn canh. Be sẽ nhớ lượt tìm này.
2. Trả lời các hộp thoại xin quyền của Be. Với quyền vị trí, nên chọn "Trong khi dùng ứng dụng" để hộp thoại không hiện lại và che màn hình.
3. Mở **Săn vé Be**, bấm **Mở cài đặt Trợ năng** và bật dịch vụ **Săn vé Be**. Nếu Android chặn vì "cài đặt bị hạn chế", làm theo hướng dẫn hiện trong app.
4. Chặng mặc định là **Hồ Chí Minh → Vinh, 2 hành khách**. Nếu bạn canh chặng khác, bấm **Lấy chặng từ Be**.

## Sử dụng

1. Bấm **Sửa điều kiện** để đặt ngưỡng giá, chu kỳ và khoảng ngày, rồi **Lưu thay đổi**.
2. Bấm **Bắt đầu canh**. App kiểm tra ngay một lượt rồi chuyển sang màn hình chờ màu đen.
3. Chạm một lần vào màn hình đen để mở lại app.
4. Bấm vào một ngày bay để xem lịch sử giá của ngày đó.
5. Bấm **Dừng canh** để ngừng.

Có thể sửa điều kiện khi đang canh; app áp dụng từ lượt kế tiếp. Lượt theo lịch sẽ được hoãn nếu bạn vừa dùng app trong 5 phút gần nhất.

## Khi gặp lỗi

Lỗi luôn được ghi trong **Nhật ký** ở màn hình chính, kể cả khi app không nhắn lỗi qua Telegram.

| Thông báo | Cách xử lý |
|---|---|
| Không mở được Be, hoặc Be đang bị hộp thoại khác che | Mở Be, đóng hộp thoại hoặc quảng cáo đang hiện. Cũng có thể do app khác được mở giữa lúc quét. |
| Không về được trang tìm vé của Be | Kiểm tra Be có bị đăng xuất không. |
| Be đang tìm …, nhưng app đang canh … | Tìm lại đúng chặng và số hành khách trong Be, hoặc bấm **Lấy chặng từ Be** để canh theo Be. |
| Điện thoại đang khóa | Mở khóa máy và để máy không khóa khi đang canh. |
| Giá tải quá lâu hoặc không khớp giá trên tab | Thường do mạng chậm; app tự thử lại ở lượt sau. |

## Đổi chặng bay hoặc số hành khách

1. Trong **Be**, tìm vé máy bay một chiều với chặng và số hành khách mới.
2. Mở **Săn vé Be → Sửa điều kiện**, chỉnh ngưỡng giá và khoảng ngày cho hợp với chặng mới.
3. Bấm **Lấy chặng từ Be**. App lưu các điều kiện đang nhập, mở Be, đọc chặng và số hành khách trên trang kết quả, lưu lại rồi quay về app.

Nếu đang canh, app kiểm tra ngay theo chặng mới. Nếu không đọc được, app hiện lý do và giữ chặng cũ. Khi chặng hoặc số hành khách thay đổi, danh sách vé đã báo được xóa. Lịch sử giá được lưu riêng cho từng chặng và số hành khách; chọn lại chặng cũ thì xem lại được lịch sử cũ.

App chỉ canh một chặng tại một thời điểm.

Phần đọc giá mới được thử với chuyến **bay thẳng** Hồ Chí Minh → Vinh. Chặng có chuyến nối hoặc chuyến quốc tế có thể hiển thị khác; khi không đọc được, app báo lỗi cho ngày đó.

## Cấu trúc code

```
app/src/main/kotlin/vn/sanve/be/
├── core/                    Logic thuần Kotlin, không phụ thuộc Android
│   ├── BeScreen.kt          Đọc màn hình Be: trang, ngày, giá, chuyến bay
│   ├── FareScanner.kt       Các bước tìm vé và quét từng ngày
│   └── AlertPolicy.kt       Khi nào cần báo vé
├── BeWatchService.kt        Dịch vụ Trợ năng, lịch chạy, màn hình chờ
├── AccessibilityBeDevice.kt Đọc và bấm trên màn hình Be
├── ClickTarget.kt           Danh sách nút được phép bấm
├── WatchCycle.kt            Một lượt kiểm tra: quét, báo vé, báo lỗi
├── PriceHistory.kt          Lưu và phân loại thay đổi giá
├── HistoryActivity.kt       Màn hình lịch sử giá
├── ConditionsActivity.kt    Màn hình điều kiện canh và chặng bay
├── FareRow.kt               Nội dung từng dòng ngày bay
├── FlightPathView.kt        Đường bay, máy bay tới nơi khi đến lượt kế tiếp
└── MainActivity.kt          Màn hình chính
```

Chạy test và lint:

```bash
./gradlew testDebugUnitTest lintDebug
```

## Quyền riêng tư

- App chỉ đọc cửa sổ của Be và chỉ bấm các nút trong `ClickTarget.kt`.
- Cài đặt và lịch sử giá lưu trên điện thoại. App chỉ kết nối mạng tới Telegram để gửi tin nhắn.

## Giấy phép

[MIT](LICENSE). Font [Be Vietnam Pro](https://github.com/bettergui/BeVietnamPro) dùng giấy phép [SIL Open Font License 1.1](licenses/BeVietnamPro-OFL.txt).
