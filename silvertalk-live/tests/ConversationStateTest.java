import kr.silvertalk.live.ConversationState;
import kr.silvertalk.live.ConversationState.Mode;
import kr.silvertalk.live.ConversationState.Slot;

public class ConversationStateTest {
  private static void check(boolean ok, String why) { if (!ok) throw new AssertionError(why); }
  public static void main(String[] args) {
    ConversationState s = new ConversationState();
    check(s.start() == -1, "기존 Gemini 선택 시 시작 금지");
    s.select(Slot.LIVE);
    long first = s.start();
    s.ptt(true);
    check(!s.microphoneEnabled(), "연결 전에 마이크 사용 금지");
    check(s.connected(first), "연결 완료");
    check(!s.microphoneEnabled(), "명시적 입력 전 마이크 사용 금지");
    s.ptt(true);
    check(s.microphoneEnabled(), "PTT 누름");
    s.ptt(false);
    check(!s.microphoneEnabled(), "PTT 놓음");
    s.continuous(true);
    check(s.speaking(first) && !s.microphoneEnabled(), "AI 답변 중에는 연속 모드에서도 마이크를 닫는다");
    check(!s.resumeAfterPlayback(first,false,500), "응답 패킷 사이에서 마이크를 열지 않는다");
    s.replyComplete(first);
    check(!s.resumeAfterPlayback(first,true,600), "스피커 버퍼가 남아 있다");
    check(!s.resumeAfterPlayback(first,false,700), "재생 직후 에코가 잦아들 때까지 대기");
    check(s.resumeAfterPlayback(first,false,920) && s.microphoneEnabled(), "연속 모드가 다시 듣는다");
    s.continuous(false);
    s.ptt(true);
    s.speaking(first);
    s.ptt(true);
    s.replyComplete(first);
    s.resumeAfterPlayback(first,false,1000);
    check(s.resumeAfterPlayback(first,false,1220) && !s.microphoneEnabled(), "답변 중 누른 PTT는 다음 턴에 전달하지 않는다");
    s.speaking(first);
    s.stopReadout(first-1);
    check(s.mode()==Mode.SPEAKING,"이전 읽기 종료 이벤트는 무시한다");
    s.stopReadout(first);
    s.ptt(true);
    check(s.mode()==Mode.LISTENING&&s.microphoneEnabled(),"기기 읽기를 멈춘 새 PTT는 즉시 질문을 받는다");
    s.select(Slot.EXISTING_GEMINI);
    check(s.mode() == Mode.OFF && !s.microphoneEnabled(), "전환 시 닫기");
    s.select(Slot.LIVE);
    long second = s.start();
    check(!s.connected(first) && s.mode() == Mode.CONNECTING, "늦게 도착한 이전 연결 무시");
    check(s.connected(second), "새 연결");
    s.continuous(true);
    check(s.failed(second) && !s.microphoneEnabled(), "오류 시 마이크 닫기");
    check(!s.connected(second), "오류 뒤 늦은 연결 무시");
    s.stop();
    check(!s.speaking(second), "종료 뒤 응답 무시");
    System.out.println("ConversationStateTest 통과");
  }
}
