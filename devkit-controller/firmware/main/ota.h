#pragma once

#include <stdbool.h>

void silvertalk_ota_start(const char *key, bool (*can_update)(void));
