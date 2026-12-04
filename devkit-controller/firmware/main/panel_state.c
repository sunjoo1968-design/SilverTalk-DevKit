#include "panel_state.h"

PanelView panel_view(PanelState *panel, PanelInput input) {
    enum { SWITCH_HOLD_MS=3000, MIC_HOLD_MS=350 };
    bool active=input.linked&&!input.phone_asleep&&input.mode!=0;
    if (input.slot!=panel->slot) {
        panel->slot=input.slot;
        panel->talk_confirmed=false;
        if (active||panel->was_active||panel->switching) {
            panel->switching=true;
            panel->switch_at=input.now_ms;
        }
    }
    panel->was_active=active;
    if (!input.linked||input.phone_asleep) {
        panel->switching=false;
        panel->talk_confirmed=false;
        return PANEL_NORMAL;
    }
    if (panel->switching) {
        if (input.mode==4&&input.reported_slot==input.slot) panel->switch_at=input.now_ms;
        if (input.now_ms-panel->switch_at>=SWITCH_HOLD_MS) panel->switching=false;
        if (panel->switching&&(input.mode==0||input.reported_slot!=input.slot)) {
            panel->talk_confirmed=false;
            return PANEL_SWITCH_READY;
        }
    }
    if (!active||!input.ptt_held||input.mode==4||input.mode==5) {
        panel->talk_confirmed=false;
        return PANEL_NORMAL;
    }
    if (input.mode==3) {
        panel->talk_confirmed=true;
        panel->open_at=input.now_ms;
    } else if (input.now_ms-panel->open_at>=MIC_HOLD_MS) {
        panel->talk_confirmed=false;
    }
    return panel->talk_confirmed?PANEL_PTT_TALK:PANEL_PTT_WAIT;
}
