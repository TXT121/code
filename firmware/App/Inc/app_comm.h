#ifndef APP_COMM_H
#define APP_COMM_H

#include "app_types.h"
#include <stdbool.h>

void AppComm_Init(void);
void AppComm_TaskStep(void);
bool AppComm_ReportSample(const EnvSample_t *sample);
void AppComm_FillStatus(SystemStatus_t *sys);
const char *AppComm_GetActiveHost(void);
bool AppComm_IsEspReady(void);

#endif /* APP_COMM_H */
