#pragma once

#include <stdbool.h>
#include <stdint.h>

typedef enum {
    PANEL_NORMAL, PANEL_SWITCH_READY, PANEL_PTT_WAIT, PANEL_PTT_TALK
} PanelView;

typedef struct {
    unsigned slot;
    bool was_active, switching, talk_confirmed;
    uint32_t switch_at, open_at;
} PanelState;

typedef struct {
    uint32_t now_ms;
    unsigned slot, reported_slot, mode;
    bool linked, phone_asleep, ptt_held;
} PanelInput;

PanelView panel_view(PanelState *panel, PanelInput input);
