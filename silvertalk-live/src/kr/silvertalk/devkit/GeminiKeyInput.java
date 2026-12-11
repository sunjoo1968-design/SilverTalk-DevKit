package kr.silvertalk.devkit;

final class GeminiKeyInput {
  private GeminiKeyInput() {}

  static String normalize(String pasted){
    String candidate=pasted.trim();
    // The provider defines the credential format and authenticates it on connection.
    return candidate.matches("[A-Za-z0-9._~+/=-]{20,4096}")?candidate:null;
  }
}
