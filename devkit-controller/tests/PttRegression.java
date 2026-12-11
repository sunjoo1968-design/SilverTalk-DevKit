package kr.silvertalk.devkit;
final class PttRegression {
  private static void check(boolean ok) { if (!ok) throw new AssertionError(); }
  public static void main(String[] args) {
    PttState p = new PttState();
    p.enable();
    p.context(1,true,false);
    check(p.muted(1));
    p.input(false,2);
    p.input(true,3);
    check(!p.muted(3));
    p.input(false,4);
    check(p.muted(4));
    p.input(true,5);
    p.disconnected();
    check(p.muted(5));
    p.input(true,6);
    check(p.muted(6));
    p.input(false,7);
    p.input(true,8);
    check(!p.muted(8));
    check(p.muted(759));
    p.holdLease(1800);
    p.input(false,1000);
    p.input(true,1010);
    check(!p.muted(2000));
    p.input(true,2010);
    check(!p.muted(3000));
    p.input(false,3010);
    check(p.muted(3010));
    p.input(true,3020);
    check(p.muted(4821));
    p.input(true,4830);
    check(p.muted(4830));
    p.input(false,5000);
    p.input(true,5010);
    p.context(1,false,false,5100,900);
    check(!p.muted(5500));
    p.context(1,true,false,5600,900);
    p.context(1,false,false,5700,900);
    check(!p.muted(6500));
    p.context(1,false,false,6600,900);
    p.context(1,true,false,6610,900);
    check(p.muted(6610));
    p.input(false,6650);
    p.context(1,true,false,6700,900);
    p.input(true,6710);
    long open=p.epoch();
    check(!p.permits(1,true,open,8600));
    System.out.println("PTT start, press, release, disconnect, re-arm and timeout passed");
  }
}
