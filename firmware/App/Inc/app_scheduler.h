#ifndef APP_SCHEDULER_H
#define APP_SCHEDULER_H

void AppScheduler_Init(void);
void AppScheduler_OnTim2Tick10ms(void);
void AppScheduler_LoopOnce(void);

#endif /* APP_SCHEDULER_H */
