#ifndef APP_UI_H
#define APP_UI_H

#include "app_types.h"
#include "bsp_board.h"

void AppUI_Init(void);
void AppUI_NextPage(void);
UiPage_t AppUI_GetPage(void);
void AppUI_HandleKey(const KeyEvent_t *ev);
void AppUI_Render(const EnvSample_t *sample, const SystemStatus_t *sys);

#endif /* APP_UI_H */
