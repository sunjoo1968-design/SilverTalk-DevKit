# SilverTalk 원격 관리 중계

제작자 SunjooAn · NAS 중계 1.21.9-dev · Python 중계 1.20.0-dev

## ipTIME NAS1dual 설치

NAS 중계는 NAS1dual의 Apache HTTPS와 PHP 7.4에서 실행된다. 운영 중 PC, VPN, 외부 중계 서버는 필요 없다. SilverTalk Live와 관리 앱 모두 1.21.6-dev 이상을 사용한다. 공개 APK는 Android가 신뢰하는 HTTPS 인증서로 서버를 확인한다. 자체 서명 인증서를 쓰는 가족용 APK는 프로젝트의 `.tools/nas-profile.json`에 `host`, `port`, `sha256`을 설정한 뒤 Live와 관리 앱을 빌드한다. 지문은 인증서의 SHA-256을 콜론 없이 입력한다. 인증서를 교체하면 가족용 APK도 다시 빌드한다. 공개 빌드는 `-PublicBuild`로 개인 설정을 제외한다.

기존 설치에서 원격 서비스 설정을 추가하려면 **Document Root의 `silvertalk/index.php`만 교체**하고 Live와 관리 앱을 1.21.8-dev로 업데이트한다. `silvertalk-private`에는 기존 등록 키와 연결 상태가 저장되어 있으므로 그대로 사용한다.

자녀 폰에 실제 Google 캘린더 이름을 표시하려면 Live·관리 앱과 NAS 중계를 모두 1.21.9-dev 이상으로 업데이트한다. NAS에는 선택 가능한 캘린더의 표시 이름과 선택용 내부 ID만 저장된다. 일정 제목이나 일정 내용은 전송하지 않는다.

1. 현재 Apache의 **Document Root**를 확인한다. 예를 들어 `VOL1/web`이라면 `nas/silvertalk` 폴더를 업로드해 `VOL1/web/silvertalk/index.php`에 둔다. 테스트용 PHP 정보 페이지는 삭제한다.
2. 같은 볼륨에서 웹 폴더와 나란히 `silvertalk-private` 폴더를 만들고, 별도로 생성한 `setup.key`를 둔다. 위 예에서는 `VOL1/silvertalk-private/setup.key`이다. NAS의 PHP 실행 계정이 이 폴더에 쓰고 키를 읽을 수 있어야 한다. 폴더를 Document Root 안에 두거나 FTP·웹 공유로 공개하지 않는다.
3. Apache HTTPS 포트(예시 `8443`)와 공유기 외부 TCP 포트(예시 `18443`)를 확인한다. LTE에서 `https://nas.example.net:18443/silvertalk/index.php?route=/health`를 열어 `ok: true`, 버전, SunjooAn이 표시되는지 확인한다. 브라우저의 자체 서명 인증서 경고는 앱의 검증과 별개다.
4. 부모님 갤럭시의 **SilverTalk 관리 → 보호자 PIN → 부모님 기기의 원격 연결 설정**에서 `https://nas.example.net:18443/silvertalk/index.php`와 `setup.key` 내용을 입력한다. 외부 포트가 다르면 주소의 포트만 바꾼다.
5. 자녀 휴대전화의 **SilverTalk 관리 → 다른 장소의 부모님 기기 관리**에서 **카메라로 QR 스캔**을 누른다. 멀리 떨어져 있으면 부모님 폰의 **QR 이미지 보내기**로 전송한 원본을 저장하고, 자녀 폰의 **받은 QR 이미지 열기**로 선택한다. 두 관리 앱은 1.21.7-dev 이상이 필요하다. 확인 후 **기기 연결**을 누른다. 주소와 코드를 직접 넣는 방법도 사용할 수 있다. QR은 발급 후 15분 내 한 번만 연결에 사용한다. 자녀 폰에는 관리 APK만 설치해도 된다.

원격 관리 화면의 **새로고침**으로 최근 접속·박스 연결·오류와 설정 반영 결과를 확인한다. A/B 배정, Live 모델, 화면 방향·켜짐 유지, 박스 재연결을 요청할 수 있다. 부모님 기기가 보통 30초 주기로 확인하며 Android 절전 중에는 늦어질 수 있다. API 키, PIN, 대화 내용, 음성, 카메라 영상은 중계하지 않는다.

1.21.8-dev에서는 서비스 켜기·끄기와 검색 순위, 기본 날씨 지역, 캘린더 선택과 알림, 대화 기록·기억 사용 여부와 기록 삭제, 박스 IP, 토큰과 키 등록 상태도 관리할 수 있다. API 키 입력, 보호자 PIN 변경, 기억 메모 편집, 기록 열람, Wi-Fi 비밀번호 입력과 Android 시스템 권한 승인은 부모님 기기에서 자녀가 직접 한다.

아래는 일반 HTTPS 도메인에서 Python 중계를 운영할 때 사용하는 기존 방식이다.

중계 서버는 Python 3 표준 라이브러리와 SQLite로 동작한다. 부모님 기기에서 상태를 받고, 연결된 자녀 기기의 설정 변경을 전달한다. 원격 관리를 사용하려면 두 휴대전화가 도달할 수 있는 HTTPS 주소와 계속 켜져 있는 호스트가 필요하다. 가족이 쓰는 PC나 서버를 사용할 수 있다.

## 호스트 실행

1. 별도 값으로 설정 키를 만들고 보관한다. 출력된 키는 부모님 갤럭시에서 최초 등록할 때만 입력한다.

   ```powershell
   python -c "import secrets; print(secrets.token_urlsafe(32))"
   ```

2. `SILVERTALK_RELAY_SETUP` 환경 변수에 방금 만든 키를 설정하고 호스트에서 서버를 실행한다. SQLite 파일은 실행 계정만 읽을 수 있는 위치에 보관한다.

   ```powershell
   python .\silvertalk-relay\relay.py --bind 127.0.0.1 --port 8080 --database silvertalk-relay.sqlite3
   ```

3. HTTPS 역방향 프록시에서 중계한다. 예를 들어 Caddy 파일의 주소를 보유한 도메인으로 바꾸고, DNS를 호스트로 연결한다. 외부에는 HTTPS 프록시만 노출한다. [Caddy 역방향 프록시 설명](https://caddyserver.com/docs/caddyfile/directives/reverse_proxy)

   ```caddyfile
   silvertalk.example.net {
       reverse_proxy 127.0.0.1:8080
   }
   ```

4. 밖에서 `https://설정한-도메인/health`를 열어 `ok`와 버전이 표시되는지 확인한다.

## 갤럭시와 자녀 기기 연결

1. 부모님 갤럭시의 **SilverTalk 관리 → 보호자 PIN → 부모님 기기의 원격 연결 설정**에서 HTTPS 주소와 서버 설정 키를 입력한다.
2. 자녀 휴대전화의 **SilverTalk 관리 → 다른 장소의 부모님 기기 관리**에서 같은 HTTPS 주소와 표시된 1회용 연결 코드를 등록한다. 코드는 15분 안에 사용한다. 자녀 휴대전화에는 관리 APK만 있어도 된다.
3. 원격 화면에는 마지막 접속, 박스와 제어 서비스 상태, 절전 설정, Live 버전과 최근 오류가 표시된다. A/B 배정, Live 모델, 화면 설정, 박스 연결 재시도를 요청할 수 있다. 변경은 부모님 기기가 응답한 뒤 반영으로 표시한다. 오프라인 변경은 최대 24시간 대기한다.
4. 부모님 갤럭시에서 **원격 연결 해제**를 누르면 중계 서버가 자녀 연결 권한과 대기 요청을 지운다. 연결 코드를 다시 발급해 새 자녀 기기에서 사용하면 기존 기기의 접근 권한을 교체한다.

박스 제어 서비스가 동작하는 동안 보통 30초마다 상태를 전송한다. 백그라운드 작업도 예약하지만 Android 절전이나 인터넷 단절 중에는 접속이 늦어질 수 있다. 이 경우 마지막 확인 상태를 표시한다. 서버로 전송되는 데이터는 진단과 설정 값이며 Gemini API 키, 보호자 PIN, 캘린더, 음성, 대화 내용은 기기에 보관한다.

## 시험

```powershell
cd silvertalk-relay
python -B -m unittest -v test_relay
```

실제 외부망 시험은 부모님 갤럭시를 Wi-Fi에 두고 자녀 휴대전화를 모바일 데이터로 연결한 상태에서 한다. 마지막 접속 시각, 오프라인 표시, A/B 배정 후 반영 응답, 연결 해제 이후 자녀 기기 접근 차단을 확인한다.
