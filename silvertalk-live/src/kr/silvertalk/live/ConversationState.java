package kr.silvertalk.live;

/** Pure state machine. Hardware, microphone and network work is performed by adapters. */
public final class ConversationState {
  public enum Mode { OFF, CONNECTING, LISTENING, SPEAKING, ERROR }
  public enum Slot { EXISTING_GEMINI, LIVE }

  private Slot slot = Slot.EXISTING_GEMINI;
  private Mode mode = Mode.OFF;
  private long generation;
  private boolean held;
  private boolean continuous;
  private boolean replyComplete;
  private long playbackDrainedAt=-1;

  public Slot slot() { return slot; }
  public Mode mode() { return mode; }
  public long generation() { return generation; }
  public boolean microphoneEnabled() {
    return slot == Slot.LIVE && mode == Mode.LISTENING && (held || continuous);
  }

  /** Invalidates all outstanding session callbacks whenever selection changes. */
  public void select(Slot next) {
    if (next == null) throw new IllegalArgumentException("slot");
    if (slot == next) return;
    slot = next;
    stop();
  }

  /** Returns a token that must accompany every asynchronous session callback. */
  public long start() {
    if (slot != Slot.LIVE || mode != Mode.OFF) return -1;
    generation++;
    mode = Mode.CONNECTING;
    held = false;
    continuous = false;
    return generation;
  }

  public boolean connected(long token) {
    if (!current(token) || mode != Mode.CONNECTING) return false;
    mode = Mode.LISTENING;
    return true;
  }

  public boolean speaking(long token) {
    if (!current(token) || (mode != Mode.LISTENING && mode != Mode.SPEAKING)) return false;
    mode = Mode.SPEAKING;
    held = false;
    replyComplete = false;
    playbackDrainedAt = -1;
    return true;
  }

  public void replyComplete(long token) {
    if (current(token) && mode == Mode.SPEAKING) replyComplete = true;
  }

  public void stopReadout(long token){
    if(current(token)&&mode==Mode.SPEAKING){mode=Mode.LISTENING;replyComplete=false;playbackDrainedAt=-1;}
  }

  /** Wait for server completion, the speaker buffer, and a short audio tail. */
  public boolean resumeAfterPlayback(long token, boolean playing, long now) {
    if (!current(token) || mode != Mode.SPEAKING || !replyComplete) return false;
    if (playing) {
      playbackDrainedAt = -1;
      return false;
    }
    if (playbackDrainedAt < 0) playbackDrainedAt = now;
    if (now - playbackDrainedAt < 220) return false;
    mode = Mode.LISTENING;
    return true;
  }

  public boolean failed(long token) {
    if (!current(token) || mode == Mode.OFF || mode == Mode.ERROR) return false;
    mode = Mode.ERROR;
    held = false;
    continuous = false;
    return true;
  }

  public void ptt(boolean pressed) {
    held = pressed && slot == Slot.LIVE && mode == Mode.LISTENING;
  }

  public void continuous(boolean enabled) {
    continuous = enabled && slot == Slot.LIVE && (mode == Mode.LISTENING || mode == Mode.SPEAKING);
  }

  public void stop() {
    generation++;
    mode = Mode.OFF;
    held = false;
    continuous = false;
  }

  private boolean current(long token) { return token == generation && slot == Slot.LIVE; }
}
