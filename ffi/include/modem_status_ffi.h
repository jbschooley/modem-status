#ifndef MODEM_STATUS_FFI_H
#define MODEM_STATUS_FFI_H

#ifdef __cplusplus
extern "C" {
#endif

char* ms_providers_json(void);
char* ms_poll_best_json(const char* profiles_json, const char* env_json);
char* ms_poll_profile_json(const char* profile_json, const char* env_json);
char* ms_parse_quectel_at_json(const char* device, const char* qeng, const char* qcainfo, const char* cops);
void ms_string_free(char* ptr);

#ifdef __cplusplus
}
#endif

#endif
