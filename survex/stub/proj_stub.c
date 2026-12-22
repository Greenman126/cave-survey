/* Stand-in PROJ functions for cavern: see proj.h. */
#include <math.h>
#include <stddef.h>
#include "proj.h"

static const char *const no_proj =
    "coordinate systems are not supported in Cave Survey's cavern yet (built without PROJ)";

void proj_log_func(PJ_CONTEXT *ctx, void *app_data, PJ_LOG_FUNCTION logf) {
    (void)ctx; (void)app_data; (void)logf;
}
PJ *proj_create(PJ_CONTEXT *ctx, const char *definition) {
    (void)ctx; (void)definition; return NULL;
}
PJ *proj_create_crs_to_crs(PJ_CONTEXT *ctx, const char *s, const char *t, void *area) {
    (void)ctx; (void)s; (void)t; (void)area; return NULL;
}
PJ *proj_normalize_for_visualization(PJ_CONTEXT *ctx, const PJ *obj) {
    (void)ctx; (void)obj; return NULL;
}
PJ *proj_destroy(PJ *p) { (void)p; return NULL; }
int proj_angular_input(PJ *p, PJ_DIRECTION dir) { (void)p; (void)dir; return 0; }
PJ_COORD proj_trans(PJ *p, PJ_DIRECTION direction, PJ_COORD coord) {
    (void)p; (void)direction;
    coord.v[0] = coord.v[1] = coord.v[2] = coord.v[3] = HUGE_VAL;
    return coord;
}
PJ_FACTORS proj_factors(PJ *p, PJ_COORD lp) {
    PJ_FACTORS f = {0};
    (void)p; (void)lp;
    return f;
}
PJ_TYPE proj_get_type(const PJ *obj) { (void)obj; return PJ_TYPE_UNKNOWN; }
int proj_errno(const PJ *p) { (void)p; return 1; }
int proj_errno_reset(const PJ *p) { (void)p; return 0; }
int proj_context_errno(PJ_CONTEXT *ctx) { (void)ctx; return 1; }
const char *proj_errno_string(int err) { (void)err; return no_proj; }
const char *proj_context_errno_string(PJ_CONTEXT *ctx, int err) { (void)ctx; (void)err; return no_proj; }
