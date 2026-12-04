#include <assert.h>
#include <stdio.h>

#include "panel_state.h"

static void ptt_uses_confirmed_microphone_state(void) {
    PanelState panel={.slot=1};
    PanelInput input={.slot=1,.reported_slot=1,.mode=2,.linked=true,.ptt_held=true};
    assert(panel_view(&panel,input)==PANEL_PTT_WAIT);
    input.now_ms=120;
    input.mode=3;
    assert(panel_view(&panel,input)==PANEL_PTT_TALK);
    input.now_ms=245;
    input.mode=2;
    assert(panel_view(&panel,input)==PANEL_PTT_TALK);
    input.now_ms=370;
    input.mode=1;
    assert(panel_view(&panel,input)==PANEL_PTT_TALK);
    input.now_ms=470;
    assert(panel_view(&panel,input)==PANEL_PTT_WAIT);
    input.now_ms=500;
    input.mode=3;
    assert(panel_view(&panel,input)==PANEL_PTT_TALK);
    input.ptt_held=false;
    input.mode=2;
    assert(panel_view(&panel,input)==PANEL_NORMAL);
    input.ptt_held=true;
    assert(panel_view(&panel,input)==PANEL_PTT_WAIT);
    input.mode=3;
    assert(panel_view(&panel,input)==PANEL_PTT_TALK);
    input.linked=false;
    assert(panel_view(&panel,input)==PANEL_NORMAL);
}

static void handoff_keeps_ready_until_fresh_feedback(void) {
    PanelState panel={.slot=1};
    PanelInput input={.slot=1,.reported_slot=1,.mode=2,.linked=true};
    assert(panel_view(&panel,input)==PANEL_NORMAL);
    input.now_ms=125;
    input.slot=2;
    input.mode=0;
    assert(panel_view(&panel,input)==PANEL_SWITCH_READY);
    input.now_ms=1000;
    input.reported_slot=2;
    assert(panel_view(&panel,input)==PANEL_SWITCH_READY);
    input.now_ms=2000;
    input.mode=4;
    assert(panel_view(&panel,input)==PANEL_NORMAL);
    input.now_ms=3000;
    input.mode=2;
    assert(panel_view(&panel,input)==PANEL_NORMAL);
    input.now_ms=3125;
    input.mode=0;
    assert(panel_view(&panel,input)==PANEL_SWITCH_READY);

    input.now_ms=3200;
    input.slot=1;
    input.mode=2;
    assert(panel_view(&panel,input)==PANEL_SWITCH_READY);
    input.now_ms=3300;
    input.reported_slot=1;
    input.mode=4;
    assert(panel_view(&panel,input)==PANEL_NORMAL);
    input.now_ms=3400;
    input.mode=0;
    assert(panel_view(&panel,input)==PANEL_SWITCH_READY);
    input.phone_asleep=true;
    assert(panel_view(&panel,input)==PANEL_NORMAL);

    input.phone_asleep=false;
    input.slot=2;
    assert(panel_view(&panel,input)==PANEL_NORMAL);
    input.mode=2;
    input.reported_slot=2;
    assert(panel_view(&panel,input)==PANEL_NORMAL);
    input.slot=1;
    input.mode=0;
    assert(panel_view(&panel,input)==PANEL_SWITCH_READY);
    input.now_ms=6400;
    assert(panel_view(&panel,input)==PANEL_NORMAL);

    input.mode=2;
    input.reported_slot=1;
    assert(panel_view(&panel,input)==PANEL_NORMAL);
    input.slot=2;
    assert(panel_view(&panel,input)==PANEL_SWITCH_READY);
    input.linked=false;
    assert(panel_view(&panel,input)==PANEL_NORMAL);
}

int main(void) {
    ptt_uses_confirmed_microphone_state();
    handoff_keeps_ready_until_fresh_feedback();
    puts("PASS: PTT stability, both A/B directions, screen-off, loss, handoff timeout");
    return 0;
}
