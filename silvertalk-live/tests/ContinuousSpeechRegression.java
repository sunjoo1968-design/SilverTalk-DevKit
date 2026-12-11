package kr.silvertalk.devkit;

final class ContinuousSpeechRegression {
  public static void main(String[] args){
    ContinuousSpeech voice=new ContinuousSpeech();
    int[] calls={0,0,0};
    ContinuousSpeech.Sink sink=new ContinuousSpeech.Sink(){
      @Override public void start(){calls[0]++;}
      @Override public void audio(byte[] pcm){calls[1]++;}
      @Override public void end(){calls[2]++;}
    };
    byte[] quiet=new byte[1600], speech=new byte[1600], softer=new byte[1600];
    for(int i=1;i<speech.length;i+=2){speech[i]=8;softer[i]=5;}
    for(int i=0;i<8;i++)voice.accept(quiet,sink);
    voice.accept(speech,sink);
    voice.accept(softer,sink);
    voice.accept(speech,sink);
    check(calls[0]==0);
    voice.accept(softer,sink);
    check(calls[0]==1&&calls[1]==5);
    for(int i=0;i<19;i++)voice.accept(quiet,sink);
    check(calls[2]==0);
    voice.accept(quiet,sink);
    check(calls[2]==1);
    voice.reset();
    voice.finish(sink);
    check(calls[2]==1);
    voice.newSession();
    for(int i=0;i<700;i++)voice.accept(speech,sink);
    check(calls[0]==1&&calls[2]==1);
    LiveIdle idle=new LiveIdle();
    idle.start(0);
    idle.activity(20000);
    check(idle.continuousExpired(30000));
    idle.conversation(29000);
    check(!idle.continuousExpired(58999)&&idle.continuousExpired(59000));
    System.out.println("Hands-free speech, steady noise, confirmed conversation timeout passed");
  }

  private static void check(boolean ok){if(!ok)throw new AssertionError();}
}
