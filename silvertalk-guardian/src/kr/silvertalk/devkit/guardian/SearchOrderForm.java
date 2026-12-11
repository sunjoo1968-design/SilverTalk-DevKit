package kr.silvertalk.devkit.guardian;

import android.content.Context;
import android.graphics.Color;
import android.widget.ArrayAdapter;
import android.widget.LinearLayout;
import android.widget.Spinner;
import android.widget.TextView;
import kr.silvertalk.devkit.SearchPriority;

final class SearchOrderForm {
  private final Spinner[] ranks=new Spinner[SearchPriority.IDS.length];

  SearchOrderForm(Context context,LinearLayout parent,String current){
    String[] order=(SearchPriority.valid(current)?current:SearchPriority.DEFAULT).split(",");
    for(int i=0;i<ranks.length;i++){
      TextView label=new TextView(context);
      label.setTextColor(Color.WHITE);
      label.setText("검색 "+(i+1)+"순위");
      parent.addView(label);
      Spinner rank=new Spinner(context);
      ArrayAdapter<String> items=new ArrayAdapter<>(context,android.R.layout.simple_spinner_item,SearchPriority.LABELS);
      items.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
      rank.setAdapter(items);
      rank.setSelection(java.util.Arrays.asList(SearchPriority.IDS).indexOf(order[i]));
      parent.addView(rank);
      ranks[i]=rank;
    }
    TextView note=new TextView(context);
    note.setTextColor(Color.WHITE);
    note.setText("꺼진 서비스는 건너뜁니다. 연합뉴스 RSS는 뉴스 요청에만 사용합니다.");
    parent.addView(note);
  }

  String order(){
    String[] values=new String[ranks.length];
    for(int i=0;i<ranks.length;i++)values[i]=SearchPriority.IDS[ranks[i].getSelectedItemPosition()];
    String order=String.join(",",values);
    if(!SearchPriority.valid(order))throw new IllegalArgumentException("검색 순위마다 서로 다른 서비스를 선택해 주세요.");
    return order;
  }
}
