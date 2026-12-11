package kr.silvertalk.devkit;

final class GeminiKeyInputRegression {
  public static void main(String[] args){
    String legacy="AIzaSynthetic_for_an_offline_test";
    String auth="AQ.Synthetic_for_an_offline_test";
    check(legacy.equals(GeminiKeyInput.normalize(legacy)), "standard key");
    check(auth.equals(GeminiKeyInput.normalize(auth)), "AI Studio authorization key with a period");
    check(auth.equals(GeminiKeyInput.normalize(" \n"+auth+"\r\n ")), "clipboard whitespace");
    check(GeminiKeyInput.normalize("AQ. Fake_key_with_a_space") == null, "internal space");
    check(GeminiKeyInput.normalize("AQ.••••••••••••••••••••") == null, "masked display key");
    System.out.println("Standard and Gemini authorization key input checks passed");
  }

  private static void check(boolean pass,String label){
    if(!pass)throw new AssertionError(label);
  }
}
