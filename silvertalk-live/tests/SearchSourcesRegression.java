package kr.silvertalk.devkit;

import org.json.JSONObject;

final class SearchSourcesRegression {
  public static void main(String[] args) throws Exception {
    JSONObject setup=new JSONObject(GeminiLive.setupMessage("2026-12-11")).getJSONObject("setup");
    check(setup.getString("model").equals("models/gemini-4-live"),"Live model");
    check(setup.getJSONArray("tools").getJSONObject(0).has("googleSearch"),"Google Search activated");
    check(setup.getJSONObject("realtimeInputConfig").getString("activityHandling").equals("NO_INTERRUPTION"),
        "Barge-in remains disabled");
    check(setup.has("inputAudioTranscription")&&setup.has("outputAudioTranscription"),"Question and response transcriptions");
    JSONObject alternate=new JSONObject(GeminiLive.setupMessage("2026-12-11","gemini-3.8-live","Kore",
        "approved memory","saved conversation")).getJSONObject("setup");
    check(alternate.getString("model").equals("models/gemini-3.8-live"),"Guardian model selection");
    check(alternate.getJSONObject("generationConfig").getJSONObject("speechConfig").getJSONObject("voiceConfig")
        .getJSONObject("prebuiltVoiceConfig").getString("voiceName").equals("Kore"),"Voice selection");
    check(alternate.getJSONObject("systemInstruction").toString().contains("saved conversation"),"Approved quota continuation");
    GeminiLive.Failure limit=GeminiLive.error(429,"");
    check(limit.quota&&!limit.retry,"Google quota halts automatic retries");
    check(GeminiLive.error(1011,"RESOURCE_EXHAUSTED").quota,"Quota in WebSocket close reason");
    check(!GeminiLive.error(1011,"RESOURCE_EXHAUSTED").quotaBilling,"Ordinary quota stays paused");
    check(GeminiLive.error(1011,"Quota exceeded; check plan and billing").quotaBilling,"Billing quota can use audio-only setup");
    JSONObject audioOnly=new JSONObject(GeminiLive.setupMessage("2026-12-11","gemini-4-live","Zephyr","","",false))
        .getJSONObject("setup");
    check(!audioOnly.has("tools")&&audioOnly.has("outputAudioTranscription"),"Audio-only retains transcription without search");
    check(GeminiLive.error(1008,"inactivity").retry&&!GeminiLive.error(1008,"inactivity").quota,
        "Server idle disconnect does not exhaust quota");
    check(GeminiLive.error(1011,"Connection reset").retry,"Transient disconnect remains retryable");

    SearchSources sources=new SearchSources();
    check(!sources.update(new JSONObject("{\"modelTurn\":{}}")),"First answer begins empty");
    check(sources.update(new JSONObject("{\"groundingMetadata\":{\"groundingChunks\":["
        +"{\"web\":{\"uri\":\"https://weather.example/test\",\"title\":\"Weather\"}}],"
        +"\"searchEntryPoint\":{\"renderedContent\":\"<div>Google suggestions</div>\"}}}")),"First streamed source");
    check(sources.update(new JSONObject("{\"groundingMetadata\":{\"groundingChunks\":["
        +"{\"web\":{\"uri\":\"https://weather.example/test\",\"title\":\"Weather\"}},"
        +"{\"web\":{\"uri\":\"https://news.example/story\"}},"
        +"{\"web\":{\"uri\":\"file:///private\"}}]},\"turnComplete\":true}")),"Later metadata");
    check(sources.links.size()==2 && sources.links.containsValue("news.example"),"Merge and deduplicate sources");
    check(sources.suggestion.contains("Google suggestions"),"Keep suggestions from an earlier packet");
    check(sources.update(new JSONObject("{\"modelTurn\":{}}")),"Normal follow-up clears previous sources");
    check(sources.links.isEmpty() && sources.suggestion.isEmpty(),"No stale attribution");
    check(SearchSources.webUri("javascript:alert(1)")==null
        && SearchSources.webUri("https://user@example.com/")==null,"Only public web navigation");
    System.out.println("Live Search setup and streamed grounding display tests passed");
  }

  private static void check(boolean condition,String label){
    if(!condition)throw new AssertionError(label);
  }
}
