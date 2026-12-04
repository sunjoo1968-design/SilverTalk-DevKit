idf_component_register(SRCS "main.c" "ota.c" "panel_state.c"
    PRIV_REQUIRES esp_driver_gpio esp_driver_i2c esp_driver_uart nvs_flash esp_wifi esp_netif lwip mbedtls app_update esp_timer
    EMBED_FILES "ota_public_key.der")
