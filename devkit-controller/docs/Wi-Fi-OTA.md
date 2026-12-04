# SilverTalk DevKit Wi-Fi OTA

제작자 SunjooAn · 갤럭시 앱 1.13.4 · ESP32 DevKit 펌웨어 2.1.2

대상은 ESP32-WROOM-32 DevKit 4MB입니다. 이미 OTA를 지원하는 박스는 BF414와 충전기를 연결한 채 갤럭시에서 업데이트할 수 있습니다. 새 보드와 기존 단일 앱 보드는 최초 한 번 Windows PC에서 설치합니다. [PC 플래싱 안내](펌웨어-플래싱.md)

## 갤럭시에서 업데이트

1. 배포 ZIP을 풀고 갤럭시에 `SilverTalk-DevKit-1.13.4.apk`를 설치합니다. 박스와 갤럭시를 같은 공유기의 Wi-Fi에 연결합니다. USB로 박스를 사용 중이어도 Wi-Fi OTA에는 박스의 Wi-Fi 등록이 필요합니다.
2. 통화를 끝내고 SilverTalk의 **보호자 설정 → ESP32 Wi-Fi 업데이트 → 박스 OTA 연결 확인**에서 현재 버전과 슬롯을 확인합니다. 이미 2.1.2가 표시되면 설치를 마칩니다.
3. **서명된 OTA ZIP 선택**에서 `SilverTalk-DevKit-OTA-2.1.2.zip`을 골라 **업데이트**를 누릅니다. OTA 파일은 ZIP 상태로 선택하고 완료까지 박스 전원을 유지하세요.
4. 전송과 검증이 끝나면 박스가 재부팅됩니다. 앱에서 **2.1.2 정상 부팅**을 확인합니다. 기존 Wi-Fi 설정은 그대로 사용합니다.

박스는 서명, 해시, 이미지의 버전을 확인한 뒤 새 슬롯으로 부팅합니다. 등록된 앱이 기한 내에 새 버전의 부팅을 확인하지 못하면 이전 슬롯으로 복귀합니다. [ESP-IDF OTA 및 롤백](https://docs.espressif.com/projects/esp-idf/en/latest/esp32/api-reference/system/ota.html)

## OLED 표시 시험

1. 갤럭시 화면을 끈 뒤 Gemini Live를 선택하고 대기 버튼을 짧게 한 번 누릅니다. 대기 LED가 점멸하고 OLED에 `READY`가 표시됩니다. 통화가 연결되고 음소거가 확인되면 대기 LED가 켜지고 `MUTED`가 표시됩니다.
2. 음소거 대기에서 Gemini Live → Sesame → Gemini Live 순으로 전환합니다. 연결 중에는 `READY` 또는 대기 정보를 유지하고, 각 통화가 연결되면 다시 `MUTED`가 표시됩니다.
3. Sesame 통화에서 PTT를 약 10초 누릅니다. 마이크가 열리기를 기다리는 동안 `WAIT`, 실제로 열리면 `TALK`가 표시되고 마이크 LED가 점멸합니다. 버튼을 떼고 음소거가 확인되면 `MUTED`가 잠시 표시됩니다.
4. 대기 버튼을 짧게 눌러 통화를 종료한 뒤 갤럭시 화면을 끕니다. 박스의 전면 LED가 모두 꺼지고 OLED에 크게 `Sleep`이 표시됩니다. 약 1분 동안 버튼이나 스위치를 조작하지 않으면 잠자는 얼굴과 `Z`가 조금씩 움직입니다.

## 버튼과 가로 화면

- 대기 버튼은 짧게 한 번 눌러 음소거 대화까지 연결하고, 음소거 대기에서 다시 짧게 눌러 종료합니다.
- Gemini Live에서 대기 버튼을 약 3초 누르면 카메라 공유를 켜거나 끕니다. 처음 사용 시 AI 앱의 카메라 권한을 갤럭시에서 확인합니다. [Gemini Live 카메라 안내](https://support.google.com/gemini/answer/15274899)
- 연속 대화는 GPIO33 전용 버튼을 사용합니다. 마이크가 열리면 OLED에 `LIVE`가 표시되고 GPIO13 전용 LED가 계속 켜집니다. 전용 버튼을 다시 누르거나 대기 버튼을 짧게 누르면 음소거 대기로 돌아옵니다.
- **보호자 설정 → AI 통화 중 가로 화면 요청**을 켜고 시스템 설정 변경 권한을 허용합니다. **홈 화면과 통화 종료 후에도 가로 유지**를 켜면 Galaxy A20에서 Gemini Live를 종료한 뒤에도 가로 화면이 유지됩니다. Sesame은 기존 앱의 세로 화면으로 열립니다. [Android 화면 회전 설정](https://developer.android.com/reference/android/provider/Settings.System.html#USER_ROTATION)

## 다음 버전 만들기

ESP-IDF 5.5.6에서 증가한 버전으로 빌드한 뒤, 기존 서명 키를 가진 제작 PC에서 `Build-Ota-Package.ps1`에 앱 이미지 경로와 버전을 전달합니다. 갤럭시와 ESP32는 같은 공개 키를 사용합니다. 제작용 개인 키와 비밀번호는 제작 PC에 보관합니다.
