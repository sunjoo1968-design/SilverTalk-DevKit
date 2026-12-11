package kr.silvertalk.devkit;

final class LiveIdle {
  static final long LIMIT_MS=90_000;
  static final long CONTINUOUS_LIMIT_MS=30_000;
  private long lastActivity;
  private long lastConversation;
  private boolean engaged;

  void start(long now){lastActivity=lastConversation=now;engaged=false;}
  void conversation(long now){lastConversation=now;}
  boolean continuousExpired(long now){return now-lastConversation>=CONTINUOUS_LIMIT_MS;}
  void connected(long now){if(!engaged)lastActivity=now;}
  void activity(long now){lastActivity=now;engaged=true;}
  boolean expired(long now){return now-lastActivity>=LIMIT_MS;}
  boolean canRetry(long now,int retries){return engaged&&retries<2&&now-lastActivity<45_000;}
}
