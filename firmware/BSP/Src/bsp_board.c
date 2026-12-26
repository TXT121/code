#include "bsp_board.h"

#define KEY_COUNT               4U
#define KEY_DEBOUNCE_TICKS      2U      /* 2 * 10ms = 20ms 消抖 */
#define KEY_LONG_PRESS_TICKS    80U     /* 80 * 10ms = 800ms 长按 */
#define KEY_EVENT_QUEUE_SIZE    16U

typedef struct {
    GPIO_TypeDef *port;
    uint16_t      pin;
    KeyId_t       id;
    uint8_t       debounce_cnt;
    uint16_t      hold_ticks;
    uint8_t       stable_pressed;
    uint8_t       long_reported;
} KeyChannel_t;

static KeyChannel_t s_keys[KEY_COUNT] = {
    { KEY1_GPIO_Port, KEY1_Pin, KEY_ID_K1, 0, 0, 0, 0 },
    { KEY2_GPIO_Port, KEY2_Pin, KEY_ID_K2, 0, 0, 0, 0 },
    { KEY3_GPIO_Port, KEY3_Pin, KEY_ID_K3, 0, 0, 0, 0 },
    { KEY4_GPIO_Port, KEY4_Pin, KEY_ID_K4, 0, 0, 0, 0 }
};

static KeyEvent_t s_key_queue[KEY_EVENT_QUEUE_SIZE];
static volatile uint8_t s_kq_head = 0U;
static volatile uint8_t s_kq_tail = 0U;
static volatile uint8_t s_spi1_owner = 0U; /* 0=idle, 1=TFT, 2=Flash */

static void push_key_event(KeyId_t id, KeyAction_t action)
{
    uint8_t next = (uint8_t)((s_kq_head + 1U) % KEY_EVENT_QUEUE_SIZE);
    if (next != s_kq_tail) {
        s_key_queue[s_kq_head].id = id;
        s_key_queue[s_kq_head].action = action;
        s_kq_head = next;
    }
}

void BSP_Board_Init(void)
{
    /* 确保 SPI1 两个从设备片选先全部拉高，避免总线冲突 */
    HAL_GPIO_WritePin(TFT_CS_GPIO_Port, TFT_CS_Pin, GPIO_PIN_SET);
    HAL_GPIO_WritePin(FLASH_CS_GPIO_Port, FLASH_CS_Pin, GPIO_PIN_SET);
    HAL_GPIO_WritePin(TFT_DC_GPIO_Port, TFT_DC_Pin, GPIO_PIN_SET);
    HAL_GPIO_WritePin(TFT_RES_GPIO_Port, TFT_RES_Pin, GPIO_PIN_SET);
    HAL_GPIO_WritePin(TFT_BLK_GPIO_Port, TFT_BLK_Pin, GPIO_PIN_SET);

    /* 默认拉高 ESP8266 RST */
    HAL_GPIO_WritePin(ESP_RST_GPIO_Port, ESP_RST_Pin, GPIO_PIN_SET);

    /* 关闭蜂鸣器和报警指示灯（LED/BEEP 高电平有效，PC13 低电平点亮） */
    HAL_GPIO_WritePin(BEEP_GPIO_Port, BEEP_Pin, GPIO_PIN_RESET);
    HAL_GPIO_WritePin(LED_YELLOW_GPIO_Port, LED_YELLOW_Pin, GPIO_PIN_RESET);
    HAL_GPIO_WritePin(LED_RED_GPIO_Port, LED_RED_Pin, GPIO_PIN_RESET);
    HAL_GPIO_WritePin(LED_RUN_GPIO_Port, LED_RUN_Pin, GPIO_PIN_RESET);

    s_spi1_owner = 0U;
    s_kq_head = 0U;
    s_kq_tail = 0U;
}

void BSP_SPI1_SelectTFT(void)
{
    /* 先强制释放 Flash，再选中 TFT */
    HAL_GPIO_WritePin(FLASH_CS_GPIO_Port, FLASH_CS_Pin, GPIO_PIN_SET);
    s_spi1_owner = 1U;
    HAL_GPIO_WritePin(TFT_CS_GPIO_Port, TFT_CS_Pin, GPIO_PIN_RESET);
}

void BSP_SPI1_ReleaseTFT(void)
{
    HAL_GPIO_WritePin(TFT_CS_GPIO_Port, TFT_CS_Pin, GPIO_PIN_SET);
    if (s_spi1_owner == 1U) {
        s_spi1_owner = 0U;
    }
}

void BSP_SPI1_SelectFlash(void)
{
    /* 先强制释放 TFT，再选中 Flash */
    HAL_GPIO_WritePin(TFT_CS_GPIO_Port, TFT_CS_Pin, GPIO_PIN_SET);
    s_spi1_owner = 2U;
    HAL_GPIO_WritePin(FLASH_CS_GPIO_Port, FLASH_CS_Pin, GPIO_PIN_RESET);
}

void BSP_SPI1_ReleaseFlash(void)
{
    HAL_GPIO_WritePin(FLASH_CS_GPIO_Port, FLASH_CS_Pin, GPIO_PIN_SET);
    if (s_spi1_owner == 2U) {
        s_spi1_owner = 0U;
    }
}

void BSP_LED_RunToggle(void)
{
    HAL_GPIO_TogglePin(LED_RUN_GPIO_Port, LED_RUN_Pin);
}

void BSP_AlarmIO_Update100ms(AlarmLevel_t level, bool buzzer_enabled, bool muted)
{
    static uint8_t phase = 0U;
    phase = (uint8_t)((phase + 1U) % 10U);

    if (level == ALARM_LEVEL_NONE) {
        HAL_GPIO_WritePin(LED_YELLOW_GPIO_Port, LED_YELLOW_Pin, GPIO_PIN_RESET);
        HAL_GPIO_WritePin(LED_RED_GPIO_Port, LED_RED_Pin, GPIO_PIN_RESET);
        HAL_GPIO_WritePin(BEEP_GPIO_Port, BEEP_Pin, GPIO_PIN_RESET);
        return;
    }

    if (level == ALARM_LEVEL_L1) {
        /* 一级预警：黄灯慢闪（500ms 亮 / 500ms 灭），红灯及蜂鸣器关闭 */
        GPIO_PinState yellow_on = (phase < 5U) ? GPIO_PIN_SET : GPIO_PIN_RESET;
        HAL_GPIO_WritePin(LED_YELLOW_GPIO_Port, LED_YELLOW_Pin, yellow_on);
        HAL_GPIO_WritePin(LED_RED_GPIO_Port, LED_RED_Pin, GPIO_PIN_RESET);
        HAL_GPIO_WritePin(BEEP_GPIO_Port, BEEP_Pin, GPIO_PIN_RESET);
        return;
    }

    /* 二级告警：红灯快闪（200ms 亮 / 200ms 灭）+ 间歇急促蜂鸣 */
    GPIO_PinState red_on = ((phase % 4U) < 2U) ? GPIO_PIN_SET : GPIO_PIN_RESET;
    HAL_GPIO_WritePin(LED_YELLOW_GPIO_Port, LED_YELLOW_Pin, GPIO_PIN_RESET);
    HAL_GPIO_WritePin(LED_RED_GPIO_Port, LED_RED_Pin, red_on);

    if (buzzer_enabled && !muted) {
        GPIO_PinState beep_on = ((phase % 4U) == 0U) ? GPIO_PIN_SET : GPIO_PIN_RESET;
        HAL_GPIO_WritePin(BEEP_GPIO_Port, BEEP_Pin, beep_on);
    } else {
        HAL_GPIO_WritePin(BEEP_GPIO_Port, BEEP_Pin, GPIO_PIN_RESET);
    }
}

void BSP_Keys_Scan10ms(void)
{
    for (uint8_t i = 0U; i < KEY_COUNT; i++) {
        KeyChannel_t *k = &s_keys[i];
        uint8_t raw_pressed = (HAL_GPIO_ReadPin(k->port, k->pin) == GPIO_PIN_RESET) ? 1U : 0U;

        if (raw_pressed != k->stable_pressed) {
            k->debounce_cnt++;
            if (k->debounce_cnt >= KEY_DEBOUNCE_TICKS) {
                k->stable_pressed = raw_pressed;
                k->debounce_cnt = 0U;
                if (k->stable_pressed) {
                    k->hold_ticks = 0U;
                    k->long_reported = 0U;
                } else {
                    if (!k->long_reported) {
                        push_key_event(k->id, KEY_ACT_SHORT_PRESS);
                    }
                    k->hold_ticks = 0U;
                    k->long_reported = 0U;
                }
            }
        } else {
            k->debounce_cnt = 0U;
            if (k->stable_pressed) {
                if (k->hold_ticks < 0xFFFFU) {
                    k->hold_ticks++;
                }
                if (!k->long_reported && k->hold_ticks >= KEY_LONG_PRESS_TICKS) {
                    k->long_reported = 1U;
                    push_key_event(k->id, KEY_ACT_LONG_PRESS);
                }
            }
        }
    }
}

bool BSP_Keys_PopEvent(KeyEvent_t *ev)
{
    if (ev == NULL || s_kq_head == s_kq_tail) {
        return false;
    }
    *ev = s_key_queue[s_kq_tail];
    s_kq_tail = (uint8_t)((s_kq_tail + 1U) % KEY_EVENT_QUEUE_SIZE);
    return true;
}
