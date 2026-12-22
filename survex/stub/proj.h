/* A stand-in for PROJ's proj.h, so cavern builds without PROJ.
 *
 * Cave Survey doesn't use Survex's coordinate system commands (*cs) yet. Every function here
 * fails cleanly: *cs commands give a Survex error that names this, and nothing else in cavern
 * changes. Swap in the real PROJ library when surveys need real-world coordinates. */
#ifndef CAVE_SURVEY_PROJ_STUB_H
#define CAVE_SURVEY_PROJ_STUB_H

#define PROJ_VERSION_MAJOR 9
#define PROJ_VERSION_MINOR 5
#define PROJ_VERSION_PATCH 0

typedef struct PJconsts PJ;
typedef struct pj_ctx PJ_CONTEXT;
#define PJ_DEFAULT_CTX ((PJ_CONTEXT *)0)

typedef struct { double x, y, z, t; } PJ_XYZT;
typedef struct { double x, y, z; } PJ_XYZ;
typedef struct { double lam, phi; } PJ_LP;
typedef union {
    double v[4];
    PJ_XYZT xyzt;
    PJ_XYZ xyz;
    PJ_LP lp;
} PJ_COORD;

typedef struct {
    double meridional_scale, parallel_scale, areal_scale;
    double angular_distortion, meridian_parallel_angle, meridian_convergence;
    double tissot_semimajor, tissot_semiminor;
    double dx_dlam, dx_dphi, dy_dlam, dy_dphi;
} PJ_FACTORS;

typedef enum { PJ_FWD = 1, PJ_IDENT = 0, PJ_INV = -1 } PJ_DIRECTION;

typedef enum {
    PJ_TYPE_UNKNOWN,
    PJ_TYPE_GEOGRAPHIC_2D_CRS,
    PJ_TYPE_GEOGRAPHIC_3D_CRS,
    PJ_TYPE_PROJECTED_CRS
} PJ_TYPE;

typedef void (*PJ_LOG_FUNCTION)(void *, int, const char *);

void proj_log_func(PJ_CONTEXT *ctx, void *app_data, PJ_LOG_FUNCTION logf);
PJ *proj_create(PJ_CONTEXT *ctx, const char *definition);
PJ *proj_create_crs_to_crs(PJ_CONTEXT *ctx, const char *source_crs, const char *target_crs, void *area);
PJ *proj_normalize_for_visualization(PJ_CONTEXT *ctx, const PJ *obj);
PJ *proj_destroy(PJ *p);
int proj_angular_input(PJ *p, PJ_DIRECTION dir);
PJ_COORD proj_trans(PJ *p, PJ_DIRECTION direction, PJ_COORD coord);
PJ_FACTORS proj_factors(PJ *p, PJ_COORD lp);
PJ_TYPE proj_get_type(const PJ *obj);
int proj_errno(const PJ *p);
int proj_errno_reset(const PJ *p);
int proj_context_errno(PJ_CONTEXT *ctx);
const char *proj_errno_string(int err);
const char *proj_context_errno_string(PJ_CONTEXT *ctx, int err);

#endif
