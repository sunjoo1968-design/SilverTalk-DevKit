# SilverTalk DevKit

Gemini Live, A/B 음성 서비스 전환, 국내 데이터 조회와 별도 보호자 앱의 설치 방법은 [SilverTalk Live](silvertalk-live/README.md)를 참고하세요. 제작자 SunjooAn · Live 1.21.9-dev · 관리 1.21.9-dev.

**1.21.9-dev 공개 배포 파일**

[SilverTalk Live APK](downloads/1.21.9-dev/SilverTalk-Live-1.21.9-dev.apk) · [SilverTalk 관리 APK](downloads/1.21.9-dev/SilverTalk-Guardian-1.21.9-dev.apk) · [NAS 원격 중계 ZIP](downloads/1.21.9-dev/SilverTalk-NAS-Relay-1.21.9-dev.zip)

제작자 SunjooAn · 갤럭시 앱 1.13.4 · ESP32 DevKit 펌웨어 2.1.2

대기 버튼을 한 번 짧게 누르면 음소거 대화 대기까지 이어지고, 3초 누르면 지원되는 통화의 카메라 공유를 전환합니다. 갤럭시 화면이 켜져 있으면 통화 상태가 잠시 비어도 OLED는 대기 표시를 유지합니다. 가로 유지 옵션을 켜면 Gemini Live는 통화 종료 뒤에도 가로를 유지합니다. Sesame은 기존 앱의 세로 화면으로 열립니다. [버튼과 OLED 확인](devkit-controller/docs/Wi-Fi-OTA.md#oled-표시-시험)

SilverTalk는 ESP32-WROOM-32 박스의 물리 버튼으로 갤럭시에서 AI 음성 대화를 시작하고 마이크를 제어합니다. USB 또는 Wi-Fi로 박스를 연결하고, 보호자가 A·B 위치에 ChatGPT, Gemini Live, Sesame, Pi를 배정할 수 있습니다. 음성 입출력은 갤럭시의 마이크와 스피커를 사용합니다.

## 설치와 사용

최신 배포 ZIP에는 앱 1.13.4, 서명된 OTA 펌웨어 2.1.2, PC 초기 설치 파일, 배선도와 부품표, PCB 거버와 케이스 STL이 들어 있습니다. [최신 ZIP 바로 다운로드](https://github.com/sunjoo1968-design/SilverTalk-DevKit/releases/latest/download/SilverTalk-DevKit-Latest.zip)

OTA를 지원하는 박스는 BF414를 연결한 채 **보호자 설정 → ESP32 Wi-Fi 업데이트**에서 서명된 ZIP을 선택합니다. 새 보드나 구형 단일 앱 보드는 최초 한 번 PC에서 설치합니다. 기존 SilverTalk 보드의 전환 절차는 Wi-Fi 설정을 보존합니다. [갤럭시 OTA 안내](devkit-controller/docs/Wi-Fi-OTA.md) · [PC 플래싱 안내](devkit-controller/docs/펌웨어-플래싱.md)

- [설치와 보호자 설정](devkit-controller/docs/설치안내.md)
- [ESP32 펌웨어 플래싱 상세 안내](devkit-controller/docs/펌웨어-플래싱.md)
- [GPIO 배선도](devkit-controller/docs/배선도.svg)와 [부품표](devkit-controller/docs/부품표.md)

GPIO33 연속 대화 전용 버튼으로 연속 대화를 켭니다. 전용 LED는 GPIO13에 연결합니다. 연속 대화 중 대기 버튼을 짧게 누르면 음소거 대기로 돌아옵니다.

OLED에 PTT 중에는 큰 `TALK`, 연속 대화 중에는 큰 `LIVE`가 표시됩니다. 갤럭시에서 마이크가 열린 상태를 확인한 뒤 표시하고, 다시 음소거되면 `MUTED`를 잠시 표시합니다.

통화 중 A/B 스위치를 바꾸면 새 서비스가 연결되는 동안 선택 LED와 OLED의 `READY` 표시를 유지합니다. 전환 중 다시 스위치를 바꾸면 마지막 위치를 따릅니다. 다른 기종에서는 PD 충전과 USB 호스트 동시 동작 및 사용할 AI 앱의 마이크 제어를 설치할 때 확인하세요.

통화를 종료하면 박스 전면 LED가 꺼집니다. 갤럭시 화면이 꺼지면 OLED에 큰 `Sleep`이 표시되고, 약 1분 동안 박스 입력이 없으면 잠자는 얼굴과 `Z`가 움직입니다. 대기 버튼으로 다시 준비 상태에 들어갈 수 있습니다.

## 프로토타입 PCB

PCB r1.0은 30핀 ESP32-WROOM-32 DevKit을 두 줄의 암헤더에 끼우고, 스위치·LED·OLED를 JST XH로 연결하는 84 × 74 mm 캐리어입니다.

- [PCB 제작·조립 안내와 국내 부품 구매 링크](devkit-controller/hardware/carrier-r1.0/README.md)
- [PCB 주문용 거버 ZIP](https://github.com/sunjoo1968-design/SilverTalk-DevKit/releases/download/pcb-r1.0/SilverTalk-DevKit-Carrier-r1.0-JLCPCB-Gerber.zip)
- [KiCad 설계 전체 ZIP](https://github.com/sunjoo1968-design/SilverTalk-DevKit/releases/download/pcb-r1.0/SilverTalk-DevKit-Carrier-r1.0.zip)

## 프로토타입 케이스 r1.0

84 × 74 mm 캐리어용 본체, 교체형 전면판, 분리형 상판과 갤럭시 가로·세로 거치대를 포함합니다.

- [JLC3DP용 STL ZIP](https://github.com/sunjoo1968-design/SilverTalk-DevKit/releases/download/case-r1.0/SilverTalk-DevKit-Case-r1.0-JLC3DP.zip)
- [주문·조립 안내와 1:1 전면 도면](devkit-controller/hardware/enclosure-r1.0/README.md)

## 소스 빌드

### 갤럭시 앱

Windows PowerShell, JDK 17 이상, Android SDK Platform 36과 Build Tools 35.0.0을 사용합니다. 구형 단일 앱 보드의 USB 복구 기능을 빌드하려면 최신 배포 APK에서 `assets/silvertalk-devkit-1.9.1.bin`을 추출합니다. APK가 있는 폴더에서 다음 명령을 실행합니다.

```powershell
jar xf SilverTalk-DevKit-1.13.4.apk assets/silvertalk-devkit-1.9.1.bin
```

저장소 루트에서 추출한 파일의 경로를 지정해 앱을 빌드합니다.

```powershell
.\devkit-controller\android\Build-Android.ps1 -AndroidSdk 'C:\Android\Sdk' -FirmwareImage 'C:\SilverTalk\assets\silvertalk-devkit-1.9.1.bin'
```

결과는 `devkit-controller/android/build/SilverTalk-DevKit-unsigned.apk`입니다. 새로 빌드한 APK는 본인 keystore로 서명할 수 있습니다. 배포 APK 위에 덮어 설치하려면 같은 서명이 필요하므로 일반 설치에는 GitHub Release의 서명된 APK를 사용하세요.

### ESP32 펌웨어

ESP-IDF 5.5.6 환경에서 실행합니다.

```powershell
Set-Location .\devkit-controller\firmware
idf.py set-target esp32
idf.py build
```

앱 이미지는 `build/silvertalk_controller.bin`에 생성됩니다. 갤럭시 OTA에서 사용하려면 제작용 서명 키로 패키징해야 합니다. 배포 펌웨어를 설치할 때는 위의 PC 플래싱 안내나 갤럭시 OTA 안내를 따르세요.

## 제작 정보

음성 제어 흐름은 Sesami · ChatGPT Pro Micro V1 샘플을 참고했습니다. Android USB 시리얼 코드의 저작자와 라이선스는 [USB-SERIAL-LICENSE.txt](devkit-controller/android/USB-SERIAL-LICENSE.txt)에 있습니다.
