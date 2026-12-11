package kr.silvertalk.devkit;

import android.Manifest;
import android.content.ContentUris;
import android.content.ContentValues;
import android.content.Context;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.net.Uri;
import android.provider.CalendarContract.Calendars;
import android.provider.CalendarContract.Events;
import android.provider.CalendarContract.Instances;
import android.provider.CalendarContract.Reminders;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import org.json.JSONObject;

final class LiveCalendar {
  private static final DateTimeFormatter TIME=DateTimeFormatter.ofPattern("M월 d일 HH:mm");
  private final Context context;
  private final LiveProfile profile;

  static final class Entry {
    final long id,start,end;
    final String title;
    final boolean allDay,repeating;
    Entry(long id,long start,long end,String title,boolean allDay,boolean repeating){
      this.id=id;this.start=start;this.end=end;this.title=title;this.allDay=allDay;this.repeating=repeating;
    }
  }

  static final class Change {
    final long calendar,id,start,end;
    final String title;
    final long previousStart;
    Change(long calendar,long id,String title,long start,long end,long previousStart){
      this.calendar=calendar;this.id=id;this.title=title;this.start=start;this.end=end;this.previousStart=previousStart;
    }
    String confirmation(){return stamp(start)+"에 ‘"+title+"’ 일정을 "+(id==0?"등록할까요?":"변경할까요?");}
  }

  LiveCalendar(Context context){this.context=context.getApplicationContext();profile=new LiveProfile(context);}

  boolean canRead(){return context.checkSelfPermission(Manifest.permission.READ_CALENDAR)==PackageManager.PERMISSION_GRANTED;}
  boolean canWrite(){return context.checkSelfPermission(Manifest.permission.WRITE_CALENDAR)==PackageManager.PERMISSION_GRANTED;}
  long selected(){return profile.prefs.getLong("calendarId",0);}

  List<String> choices(){
    List<String> result=new ArrayList<>();
    if(!canRead())return result;
    try(Cursor calendars=context.getContentResolver().query(Calendars.CONTENT_URI,
        new String[]{Calendars._ID,Calendars.CALENDAR_DISPLAY_NAME},Calendars.VISIBLE+"=1 AND "+Calendars.ACCOUNT_TYPE+"=?",
        new String[]{"com.google"},Calendars.CALENDAR_DISPLAY_NAME)){
      while(calendars!=null&&calendars.moveToNext())
        result.add(calendars.getLong(0)+"\t"+LiveInformation.clean(calendars.getString(1)==null?"캘린더":calendars.getString(1),80));
    }catch(RuntimeException ignored){}
    return result;
  }

  boolean select(long id){
    if(id<0||id>0&&choices().stream().noneMatch(choice->choice.startsWith(id+"\t")))return false;
    profile.prefs.edit().putLong("calendarId",id).apply();
    CalendarVoice.refresh(context);
    return true;
  }

  private boolean writable(long id){
    if(!profile.enabled("calendarWrite")||!canRead()||!canWrite()||id<=0)return false;
    try(Cursor cursor=context.getContentResolver().query(ContentUris.withAppendedId(Calendars.CONTENT_URI,id),
        new String[]{Calendars.CALENDAR_ACCESS_LEVEL},Calendars.VISIBLE+"=1 AND "+Calendars.ACCOUNT_TYPE+"=?",new String[]{"com.google"},null)){
      return cursor!=null&&cursor.moveToFirst()&&cursor.getInt(0)>=Calendars.CAL_ACCESS_CONTRIBUTOR;
    }
  }

  LiveInformation.Result agenda(String value){
    if(!profile.enabled("calendarRead"))return LiveInformation.message("보호자가 일정 조회를 꺼 두었어요.");
    if(!canRead()||selected()<=0||choices().stream().noneMatch(choice->choice.startsWith(selected()+"\t")))
      return LiveInformation.message("보호자 앱에서 이 기기에 동기화된 Google 캘린더를 선택해 주세요.");
    LocalDate date=LiveInformation.requestDate(value,LocalDate.now(LiveInformation.KOREA));
    List<Entry> entries=day(date,10);
    if(entries.isEmpty())return new LiveInformation.Result("등록된 일정이 없어요.","갤럭시 캘린더 · "+date+" 기준");
    StringBuilder text=new StringBuilder();
    for(Entry entry:entries){
      if(text.length()>0)text.append('\n');
      text.append(entry.allDay?"하루 종일":stamp(entry.start)).append(" ‘").append(entry.title).append("’ 일정이 있어요.");
    }
    if(entries.size()==10)text.append("\n처음 열 건을 안내했어요.");
    return new LiveInformation.Result(text.toString(),"갤럭시 캘린더 · "+date+" 기준");
  }

  private List<Entry> day(LocalDate date,int max){
    List<Entry> entries=new ArrayList<>();
    long start=date.atStartOfDay(LiveInformation.KOREA).toInstant().toEpochMilli();
    long end=date.plusDays(1).atStartOfDay(LiveInformation.KOREA).toInstant().toEpochMilli();
    Uri.Builder uri=Instances.CONTENT_URI.buildUpon();
    ContentUris.appendId(uri,start);
    ContentUris.appendId(uri,end);
    String[] projection={Instances.EVENT_ID,Instances.BEGIN,Instances.END,Instances.TITLE,Instances.ALL_DAY,Instances.RRULE,Instances.RDATE};
    try(Cursor events=context.getContentResolver().query(uri.build(),projection,
        Instances.CALENDAR_ID+"=? AND ("+Instances.STATUS+" IS NULL OR "+Instances.STATUS+"!=?) AND "+Instances.VISIBLE+"=1",
        new String[]{Long.toString(selected()),Integer.toString(Events.STATUS_CANCELED)},Instances.BEGIN+" ASC")){
      while(events!=null&&events.moveToNext()&&entries.size()<max){
        long begins=events.getLong(1),ends=events.getLong(2);
        boolean allDay=events.getInt(4)!=0;
        if(allDay){
          LocalDate startDay=Instant.ofEpochMilli(begins).atZone(ZoneOffset.UTC).toLocalDate();
          LocalDate endDay=Instant.ofEpochMilli(ends).atZone(ZoneOffset.UTC).toLocalDate();
          if(date.isBefore(startDay)||!date.isBefore(endDay))continue;
        }else if(begins>=end||ends<start)continue;
        String title=events.isNull(3)?"제목 없는 일정":LiveInformation.clean(events.getString(3),100);
        boolean repeating=!events.isNull(5)||!events.isNull(6);
        entries.add(new Entry(events.getLong(0),begins,ends,title,allDay,repeating));
      }
    }
    return entries;
  }

  Change prepare(JSONObject args,boolean edit){
    if(!profile.enabled("calendarWrite"))throw new IllegalArgumentException("보호자가 일정 등록과 변경을 꺼 두었어요.");
    long calendar=selected();
    if(!writable(calendar))throw new IllegalArgumentException("보호자 앱에서 수정 가능한 캘린더와 쓰기 권한을 확인해 주세요.");
    String title=LiveInformation.clean(args.optString("title"),100);
    if(title.isEmpty())throw new IllegalArgumentException("일정 제목을 알려주세요.");
    LocalDate date;
    LocalTime time;
    try{
      date=LocalDate.parse(args.optString(edit?"newDate":"date"));
      time=LocalTime.parse(args.optString("time"));
    }catch(java.time.DateTimeException ex){throw new IllegalArgumentException("일정의 날짜와 시간을 다시 알려주세요.");}
    long start=LocalDateTime.of(date,time).atZone(LiveInformation.KOREA).toInstant().toEpochMilli();
    if(start<System.currentTimeMillis()-60000||date.isAfter(LocalDate.now(LiveInformation.KOREA).plusYears(3)))
      throw new IllegalArgumentException("앞으로 3년 이내의 날짜와 시간을 알려주세요.");
    if(!edit){
      int minutes=Math.max(5,Math.min(720,args.optInt("durationMinutes",60)));
      return new Change(calendar,0,title,start,start+minutes*60000L,0);
    }
    LocalDate oldDate;
    try{oldDate=LocalDate.parse(args.optString("oldDate"));}
    catch(java.time.DateTimeException ex){throw new IllegalArgumentException("바꾸려는 일정의 기존 날짜도 알려주세요.");}
    Entry match=null;
    for(Entry entry:day(oldDate,100)){
      if(!entry.title.equals(title))continue;
      if(match!=null)throw new IllegalArgumentException("같은 제목의 일정이 여러 개예요. 캘린더에서 직접 골라 주세요.");
      match=entry;
    }
    if(match==null||match.allDay||match.repeating)throw new IllegalArgumentException("해당 일정을 찾지 못했거나 반복·종일 일정입니다. 캘린더에서 직접 변경해 주세요.");
    return new Change(calendar,match.id,match.title,start,start+Math.max(5*60000L,match.end-match.start),match.start);
  }

  LiveInformation.Result save(Change change){
    if(change.calendar!=selected()||!writable(change.calendar))return LiveInformation.message("캘린더 설정이 변경됐어요. 다시 확인해 주세요.");
    try{
      ContentValues values=new ContentValues();
      values.put(Events.DTSTART,change.start);
      values.put(Events.DTEND,change.end);
      values.put(Events.EVENT_TIMEZONE,LiveInformation.KOREA.getId());
      if(change.id==0){
        values.put(Events.CALENDAR_ID,change.calendar);
        values.put(Events.TITLE,change.title);
        values.put(Events.HAS_ALARM,1);
        Uri result=context.getContentResolver().insert(Events.CONTENT_URI,values);
        if(result==null)return LiveInformation.message("일정을 저장하지 못했어요.");
        ContentValues reminder=new ContentValues();
        reminder.put(Reminders.EVENT_ID,ContentUris.parseId(result));
        reminder.put(Reminders.MINUTES,10);
        reminder.put(Reminders.METHOD,Reminders.METHOD_ALERT);
        try{context.getContentResolver().insert(Reminders.CONTENT_URI,reminder);}catch(RuntimeException ignored){}
      }else{
        int updated=context.getContentResolver().update(Events.CONTENT_URI,values,
            Events._ID+"=? AND "+Events.CALENDAR_ID+"=? AND "+Events.DTSTART+"=? AND "+Events.TITLE+"=? AND "+Events.RRULE+" IS NULL AND "+Events.RDATE+" IS NULL",
            new String[]{Long.toString(change.id),Long.toString(change.calendar),Long.toString(change.previousStart),change.title});
        if(updated!=1)return LiveInformation.message("일정이 이미 변경됐어요. 다시 조회해 주세요.");
      }
      CalendarVoice.refresh(context);
      return new LiveInformation.Result(stamp(change.start)+" ‘"+change.title+"’ 일정을 "+(change.id==0?"등록했어요.":"변경했어요."),"갤럭시 캘린더");
    }catch(RuntimeException ex){return LiveInformation.message("일정을 저장하지 못했어요.");}
  }

  private static String stamp(long epoch){return TIME.format(Instant.ofEpochMilli(epoch).atZone(LiveInformation.KOREA));}
}
