#ifndef ST7735_H
#define ST7735_H

#include "main.h"
#include <stdbool.h>
#include <stdint.h>

#define ST7735_WIDTH    128U
#define ST7735_HEIGHT   160U

/* RGB565 常用色定义 */
#define COLOR_BLACK     0x0000U
#define COLOR_WHITE     0xFFFFU
#define COLOR_RED       0xF800U
#define COLOR_GREEN     0x07E0U
#define COLOR_BLUE      0x001FU
#define COLOR_CYAN      0x07FFU
#define COLOR_YELLOW    0xFFE0U
#define COLOR_ORANGE    0xFD20U
#define COLOR_GRAY      0x8410U
#define COLOR_DARK_BG   0x10A2U
#define COLOR_NAVY      0x000FU

void ST7735_Init(void);
void ST7735_SetBacklight(bool on);
void ST7735_FillScreen(uint16_t color);
void ST7735_FillRect(uint16_t x, uint16_t y, uint16_t w, uint16_t h, uint16_t color);
void ST7735_DrawHLine(uint16_t x, uint16_t y, uint16_t w, uint16_t color);
void ST7735_DrawChar(uint16_t x, uint16_t y, char ch, uint16_t fg, uint16_t bg);
void ST7735_DrawString(uint16_t x, uint16_t y, const char *str, uint16_t fg, uint16_t bg);
void ST7735_DrawStringScaled2x(uint16_t x, uint16_t y, const char *str, uint16_t fg, uint16_t bg);

#endif /* ST7735_H */
