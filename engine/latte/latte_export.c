// export layouts are mirrored in Snapshot.java and LevelData.java

#include <math.h>
#include <stdint.h>
#include <stdlib.h>
#include <string.h>

#include "latte_api.h"

#include "d_player.h"
#include "d_think.h"
#include "doomstat.h"
#include "hu_crosshair.h"
#include "i_video.h"
#include "info.h"
#include "m_array.h"
#include "m_fixed.h"
#include "m_swap.h"
#include "p_maputl.h"
#include "p_mobj.h"
#include "p_tick.h"
#include "r_data.h"
#include "r_bmaps.h"
#include "r_bsp.h"
#include "r_draw.h"
#include "r_defs.h"
#include "r_main.h"
#include "r_plane.h"
#include "r_sky.h"
#include "r_skydefs.h"
#include "r_state.h"
#include "r_things.h"
#include "st_stuff.h"
#include "st_sbardef.h"
#include "st_widgets.h"
#include "s_sound.h"
#include "sounds.h"
#include "r_swirl.h"
#include "r_tranmap.h"
#include "tables.h"
#include "v_patch.h"
#include "v_video.h"
#include "w_wad.h"

static int ViewColormap(void);

extern int extra_level_brightness;

int latte_level_epoch;

extern int numtextures;
extern boolean latte_host_steve(const player_t *player);
void latte_look_state(int *out6);

#define HDR 32
#define DYN_HDR 39

static const vertex_t **extra_verts;
static int num_extra, extra_cap, extra_epoch = -1;

static boolean OwnVertex(const vertex_t *v)
{
    return v >= vertexes && v < vertexes + numvertexes;
}

static int ByAddress(const void *a, const void *b)
{
    const uintptr_t x = (uintptr_t)*(const vertex_t *const *)a, y = (uintptr_t)*(const vertex_t *const *)b;
    return x < y ? -1 : x > y;
}

static void CollectExtraVertices(void)
{
    if (extra_epoch == latte_level_epoch)
    {
        return;
    }
    extra_epoch = latte_level_epoch;
    num_extra = 0;
    for (int i = 0; i < numsegs; i++)
    {
        const vertex_t *ends[2] = {segs[i].v1, segs[i].v2};
        for (int e = 0; e < 2; e++)
        {
            if (ends[e] && !OwnVertex(ends[e]))
            {
                if (num_extra == extra_cap)
                {
                    extra_cap = extra_cap ? extra_cap * 2 : 1024;
                    extra_verts = realloc(extra_verts, extra_cap * sizeof(*extra_verts));
                }
                extra_verts[num_extra++] = ends[e];
            }
        }
    }
    qsort(extra_verts, num_extra, sizeof(*extra_verts), ByAddress);
    int kept = 0;
    for (int i = 0; i < num_extra; i++)
    {
        if (!kept || extra_verts[kept - 1] != extra_verts[i])
        {
            extra_verts[kept++] = extra_verts[i];
        }
    }
    num_extra = kept;
}

static int VertexIndex(const vertex_t *v)
{
    if (OwnVertex(v))
    {
        return (int)(v - vertexes);
    }
    const vertex_t **hit = bsearch(&v, extra_verts, num_extra, sizeof(*extra_verts), ByAddress);
    return hit ? numvertexes + (int)(hit - extra_verts) : -1;
}

static int StaticSize(void)
{
    CollectExtraVertices();
    return HDR + (numvertexes + num_extra) * 2 + numlines * 10 + numsides * 8 + numsectors * 20
           + numsegs * 10 + numsubsectors * 3 + numnodes * 14;
}

static int SectorIndex(const sector_t *s)
{
    return s ? (int)(s - sectors) : -1;
}

static int Intern(const byte **seen, int *count, int max, const byte *p, int full)
{
    if (!p)
    {
        return 0;
    }
    for (int i = 0; i < *count; i++)
    {
        if (seen[i] == p)
        {
            return i + 1;
        }
    }
    if (*count == max)
    {
        return full;
    }
    seen[*count] = p;
    return ++*count;
}

#define MAX_TRANMAPS 128
static const byte *level_tranmaps[MAX_TRANMAPS];
static int num_level_tranmaps;

static int TranmapId(const byte *map)
{
    return Intern(level_tranmaps, &num_level_tranmaps, MAX_TRANMAPS, map, 1);
}

#define MAX_TRANSLATIONS 64
static const byte *seen_translations[MAX_TRANSLATIONS];
static int num_seen_translations;

static int TranslationId(const byte *table)
{
    return Intern(seen_translations, &num_seen_translations, MAX_TRANSLATIONS, table, 0);
}

int latte_translation_read(int id, unsigned char *dst, int cap)
{
    if (id < 1 || id > num_seen_translations || cap < 256)
    {
        return -1;
    }
    memcpy(dst, seen_translations[id - 1], 256);
    return 256;
}

static int ThingTranmap(const mobj_t *m)
{
    if (!translucency || (strictmode && demo_compatibility) || (m->flags & MF_SHADOW))
    {
        return 0;
    }
    if (m->state && m->state->tranmap)
    {
        return TranmapId(m->state->tranmap);
    }
    if (m->tranmap)
    {
        return TranmapId(m->tranmap);
    }
    if ((m->flags & MF_TRANSLUCENT) && m->state && (m->state->frame & FF_FULLBRIGHT))
    {
        return TranmapId(main_addimap);
    }
    if ((m->flags & MF_TRANSLUCENT) || (m->intflags & MIF_GHOST))
    {
        return TranmapId(main_tranmap);
    }
    return 0;
}

static int ThingTranslation(const mobj_t *m)
{
    if (m->flags_extra & MFX_COLOREDBLOOD)
    {
        return TranslationId(red2col[m->bloodcolor]);
    }
    if (m->flags & MF_TRANSLATION)
    {
        return TranslationId(translationtables - 256 + ((m->flags & MF_TRANSLATION) >> (MF_TRANSSHIFT - 8)));
    }
    return 0;
}

int latte_tranmap_read(int id, unsigned char *dst, int cap)
{
    if (id < 1 || id > num_level_tranmaps || cap < 65536)
    {
        return -1;
    }
    memcpy(dst, level_tranmaps[id - 1], 65536);
    return 65536;
}

int latte_export_static(int *buf, int cap)
{
    const int need = StaticSize();
    if (!buf || cap < need)
    {
        return need;
    }
    int *p = buf;
    memset(p, 0, HDR * sizeof(int));
    p[0] = 0x4C544553;
    p[1] = latte_level_epoch;
    p[2] = numvertexes + num_extra;
    p[3] = numlines;
    p[4] = numsides;
    p[5] = numsectors;
    p[6] = numsegs;
    p[7] = numsubsectors;
    p[8] = numnodes;
    p[9] = numtextures;
    p[10] = numflats;
    p[11] = firstflat;
    p[12] = num_sprites;
    p[13] = skyflatnum;
    p[14] = gamemap;
    p[15] = gameepisode;
    p[16] = numvertexes;
    p += HDR;

    for (int i = 0; i < numvertexes; i++)
    {
        *p++ = vertexes[i].r_x;
        *p++ = vertexes[i].r_y;
    }
    for (int i = 0; i < num_extra; i++)
    {
        *p++ = extra_verts[i]->r_x;
        *p++ = extra_verts[i]->r_y;
    }
    for (int i = 0; i < numlines; i++)
    {
        const line_t *l = &lines[i];
        *p++ = (int)(l->v1 - vertexes);
        *p++ = (int)(l->v2 - vertexes);
        *p++ = l->flags;
        *p++ = l->special;
        *p++ = l->id;
        *p++ = l->sidenum[0];
        *p++ = l->sidenum[1];
        *p++ = SectorIndex(l->frontsector);
        *p++ = SectorIndex(l->backsector);
        *p++ = TranmapId(l->tranmap);
    }
    for (int i = 0; i < numsides; i++)
    {
        const side_t *s = &sides[i];
        *p++ = SectorIndex(s->sector);
        *p++ = s->toptexture;
        *p++ = s->bottomtexture;
        *p++ = s->midtexture;
        *p++ = s->textureoffset;
        *p++ = s->rowoffset;
        *p++ = s->tint;
        *p++ = (int)s->flags;
    }
    for (int i = 0; i < numsectors; i++)
    {
        const sector_t *s = &sectors[i];
        *p++ = s->floorpic;
        *p++ = s->ceilingpic;
        *p++ = s->special;
        *p++ = s->tag;
        *p++ = s->flags;
        *p++ = s->heightsec;
        *p++ = s->floorlightsec;
        *p++ = s->ceilinglightsec;
        *p++ = s->colormap;
        *p++ = s->bottommap;
        *p++ = s->midmap;
        *p++ = s->topmap;
        *p++ = s->tint;
        *p++ = s->tintfloor;
        *p++ = s->tintceiling;
        *p++ = s->floorsky;
        *p++ = s->ceilingsky;
        *p++ = s->lightfloor;
        *p++ = s->lightceiling;
        *p++ = s->lightlevel;
    }
    for (int i = 0; i < numsegs; i++)
    {
        const seg_t *g = &segs[i];
        *p++ = VertexIndex(g->v1);
        *p++ = VertexIndex(g->v2);
        *p++ = g->offset;
        *p++ = (int)g->angle;
        *p++ = g->sidedef ? (int)(g->sidedef - sides) : -1;
        *p++ = g->linedef ? (int)(g->linedef - lines) : -1;
        *p++ = SectorIndex(g->frontsector);
        *p++ = SectorIndex(g->backsector);
        *p++ = (int)g->r_angle;
        *p++ = g->fakecontrast;
    }
    for (int i = 0; i < numsubsectors; i++)
    {
        *p++ = SectorIndex(subsectors[i].sector);
        *p++ = subsectors[i].numlines;
        *p++ = subsectors[i].firstline;
    }
    for (int i = 0; i < numnodes; i++)
    {
        const node_t *n = &nodes[i];
        *p++ = n->x;
        *p++ = n->y;
        *p++ = n->dx;
        *p++ = n->dy;
        for (int c = 0; c < 2; c++)
        {
            for (int b = 0; b < 4; b++)
            {
                *p++ = n->bbox[c][b];
            }
        }
        *p++ = n->children[0];
        *p++ = n->children[1];
    }
    return need;
}

static int NamesSize(void)
{
    return numtextures * 8 + numflats * 8 + num_sprites * 4;
}

int latte_export_names(char *buf, int cap)
{
    const int need = NamesSize();
    if (!buf || cap < need)
    {
        return need;
    }
    char *p = buf;
    for (int i = 0; i < numtextures; i++)
    {
        memcpy(p, textures[i]->name, 8);
        p += 8;
    }
    for (int i = 0; i < numflats; i++)
    {
        memcpy(p, lumpinfo[firstflat + i].name, 8);
        p += 8;
    }
    for (int i = 0; i < num_sprites; i++)
    {
        memcpy(p, sprnames[i], 4);
        p += 4;
    }
    return need;
}

#define SECTOR_STRIDE 25
#define SIDE_STRIDE 16
#define MOBJ_STRIDE 32
#define PLAYER_STRIDE 32
#define SKY_STRIDE 24

static int thing_names;

static int ThinkersReady(void);

// unnamed things get the next name; named: the last one given, -1 as it is. Returns the last
int latte_thing_names(int named)
{
    if (named >= 0)
    {
        return thing_names = named;
    }
    for (thinker_t *th = ThinkersReady() ? thinkercap.next : &thinkercap; th != &thinkercap; th = th->next)
    {
        if (th->function.p1 == (actionf_p1)P_MobjThinker && !((mobj_t *)th)->latte_id)
        {
            ((mobj_t *)th)->latte_id = ++thing_names;
        }
    }
    return thing_names;
}

static int ThinkersReady(void)
{
    return thinkercap.next != NULL && thinkercap.prev != NULL;
}

static int CountMobjs(void)
{
    int n = 0;
    if (!ThinkersReady())
    {
        return 0;
    }
    for (thinker_t *th = thinkercap.next; th != &thinkercap; th = th->next)
    {
        if (th->function.p1 == (actionf_p1)P_MobjThinker)
        {
            n++;
        }
    }
    return n;
}

#define LATTE_BRIGHTMAPS 255
static const byte *bright_masks[LATTE_BRIGHTMAPS];
static int bright_count, *bright_textures, *bright_flats, bright_built;

static int BrightId(const byte *bm)
{
    return bm == nobrightmap ? 0 : Intern(bright_masks, &bright_count, LATTE_BRIGHTMAPS, bm, 0);
}

static void BuildBrightmaps(void)
{
    if (bright_built || !texturebrightmap)
    {
        return;
    }
    bright_built = 1;
    const boolean keep = force_brightmaps;
    force_brightmaps = true;
    bright_textures = calloc(numtextures, sizeof(int));
    bright_flats = calloc(numflats, sizeof(int));
    for (int i = 0; i < numtextures; i++)
    {
        bright_textures[i] = BrightId(texturebrightmap[i]);
    }
    for (int i = 0; i < numflats; i++)
    {
        bright_flats[i] = BrightId(R_BrightmapForFlatNum(i));
    }
    for (int i = 0; i < num_sprites; i++)
    {
        BrightId(R_BrightmapForSprite(i));
    }
    for (int i = 0; i < num_states; i++)
    {
        BrightId(R_BrightmapForState(i));
    }
    force_brightmaps = keep;
}

static int ThingBright(const mobj_t *m)
{
    const byte *bm = m->state ? R_BrightmapForState((int)(m->state - states)) : nobrightmap;
    if (bm == nobrightmap)
    {
        bm = R_BrightmapForSprite(m->sprite);
    }
    return BrightId(bm);
}

int latte_brightmap_masks(unsigned char *dst, int cap)
{
    BuildBrightmaps();
    if (dst && cap >= bright_count * 256)
    {
        for (int i = 0; i < bright_count; i++)
        {
            memcpy(dst + i * 256, bright_masks[i], 256);
        }
    }
    return bright_count;
}

int latte_brightmap_ids(int *buf, int cap)
{
    BuildBrightmaps();
    const int need = 3 + (bright_textures ? numtextures + numflats : 0);
    if (!buf || cap < need || !bright_textures)
    {
        return need;
    }
    buf[0] = bright_count;
    buf[1] = numtextures;
    buf[2] = numflats;
    memcpy(buf + 3, bright_textures, numtextures * sizeof(int));
    memcpy(buf + 3 + numtextures, bright_flats, numflats * sizeof(int));
    return need;
}

static int PicNow(int pic)
{
    if (pic == skyflatnum || (pic & PL_SKYFLAT))
    {
        return pic;
    }
    return flattranslation[pic] == -1 ? pic | LATTE_PIC_SWIRL : flattranslation[pic];
}

static void SkyTex(int *q, const skytex_t *t)
{
    q[0] = texturetranslation[t->texture];
    q[1] = t->mid;
    q[2] = t->scalex;
    q[3] = t->scaley;
    q[4] = t->currx;
    q[5] = t->curry;
    q[6] = t->prevx;
    q[7] = t->prevy;
}

// r_sky.c R_SkyBlendColor, on the bottom row
typedef struct
{
    int r;
    int g;
    int b;
} sky_rgb_t;

static int CompareSkyRgb(const void *a, const void *b)
{
    const sky_rgb_t *x = a, *y = b;
    return (x->r * x->r + x->g * x->g + x->b * x->b) - (y->r * y->r + y->g * y->g + y->b * y->b);
}

static int SkyBottomColor(int tex)
{
    static short *known;
    static int known_count;
    if (tex < 0 || tex >= numtextures)
    {
        return 0;
    }
    if (known_count != numtextures)
    {
        free(known);
        known = malloc(sizeof(*known) * numtextures);
        for (int i = 0; i < numtextures; i++)
        {
            known[i] = -1;
        }
        known_count = numtextures;
    }
    if (known[tex] < 0)
    {
        byte *pal = W_CacheLumpName("PLAYPAL", PU_STATIC);
        const int width = texturewidth[tex], bottom = (textureheight[tex] >> FRACBITS) - 1;
        sky_rgb_t *colors = malloc(sizeof(*colors) * width);
        for (int i = 0; i < width; i++)
        {
            const byte c = R_GetColumn(tex, i)[bottom];
            colors[i] = (sky_rgb_t){pal[3 * c], pal[3 * c + 1], pal[3 * c + 2]};
        }
        qsort(colors, width, sizeof(*colors), CompareSkyRgb);
        known[tex] = I_GetNearestColor(pal, colors[width / 3].r, colors[width / 3].g, colors[width / 3].b);
        free(colors);
    }
    return known[tex];
}

int latte_export_dynamic(int *buf, int cap)
{
    const int nmobjs = CountMobjs();
    const int nskies = array_size(levelskies);
    const int need = DYN_HDR + numsectors * SECTOR_STRIDE + numsides * SIDE_STRIDE + nmobjs * MOBJ_STRIDE
                     + MAXPLAYERS * PLAYER_STRIDE + nskies * SKY_STRIDE;
    if (!buf || cap < need)
    {
        return need;
    }
    int *p = buf;
    BuildBrightmaps();
    memset(p, 0, DYN_HDR * sizeof(int));
    p[0] = 0x4C544544;
    p[1] = latte_level_epoch;
    p[2] = gametic;
    p[3] = leveltime;
    p[4] = oldleveltime;
    p[5] = gamestate;
    p[6] = paused;
    p[7] = menuactive;
    p[8] = automapactive;
    p[9] = demoplayback | (demorecording ? 2 : 0);
    p[10] = displayplayer;
    p[11] = consoleplayer;
    p[12] = numsectors;
    p[13] = numsides;
    p[14] = nmobjs;
    p[15] = MAXPLAYERS;
    p[16] = fractionaltic;
    p[17] = viewwindowx;
    p[18] = viewwindowy;
    p[19] = viewwidth;
    p[20] = viewheight;
    p[21] = video.width;
    p[22] = video.height;
    p[23] = projection;
    p[24] = STRICTMODE(extra_level_brightness);
    p[25] = nskies;
    p[26] = skyiscale;
    extern int latte_fuzz_style;
    p[27] = (stretchsky ? 1 : 0) | (linearsky ? 2 : 0) | (STRICTMODE_COMP(comp_skymap) ? 4 : 0) | (latte_fuzz_style & 3) << 3
          | (frozen_mode ? 32 : 0);
    p[28] = (demo_version >= DV_MBF) | (STRICTMODE(draw_nearby_sprites) ? 2 : 0)
          | ((STRICTMODE(brightmaps) || force_brightmaps) ? 4 : 0) | (uncapped ? 8 : 0);
    p[29] = ViewColormap();
    p[30] = V_ScaleX(video.deltaw) | V_ScaleX(video.deltaw + SCREENWIDTH) << 16;
    p[31] = st_height ? V_ScaleY(ST_Y) : video.height;
    {
        const int q = viewwidth / 4;
        p[32] = viewwidth >= 4 && linearskyangle ? (int) llround(linearskyangle[q] / ((0.5 - q / (double) viewwidth) * 16384.0)) : 0;
    }
    latte_look_state(p + 33);
    p += DYN_HDR;

    for (int i = 0; i < numsectors; i++)
    {
        const sector_t *s = &sectors[i];
        p[0] = s->floorheight;
        p[1] = s->ceilingheight;
        p[2] = s->oldfloorheight;
        p[3] = s->oldceilingheight;
        // r_bsp.c R_MaybeInterpolateSector
        p[4] = s->floordata && s->floorheight != s->oldfloorheight && s->oldfloorgametic == gametic - 1;
        p[5] = s->ceilingdata && s->ceilingheight != s->oldceilingheight && s->oldceilgametic == gametic - 1;
        p[6] = s->lightlevel;
        p[7] = s->floorpic;
        p[8] = PicNow(s->floorpic);
        p[9] = s->ceilingpic;
        p[10] = PicNow(s->ceilingpic);
        p[11] = s->floor_xoffs;
        p[12] = s->floor_yoffs;
        p[13] = s->old_floor_xoffs;
        p[14] = s->old_floor_yoffs;
        p[15] = s->old_floor_offs_gametic == gametic - 1;
        p[16] = s->ceiling_xoffs;
        p[17] = s->ceiling_yoffs;
        p[18] = s->old_ceiling_xoffs;
        p[19] = s->old_ceiling_yoffs;
        p[20] = s->old_ceil_offs_gametic == gametic - 1;
        p[21] = (int)s->floor_rotation;
        p[22] = (int)s->ceiling_rotation;
        p[23] = s->special;
        p[24] = s->tint;
        p += SECTOR_STRIDE;
    }
    for (int i = 0; i < numsides; i++)
    {
        const side_t *s = &sides[i];
        p[0] = s->textureoffset;
        p[1] = s->rowoffset;
        p[2] = s->oldtextureoffset;
        p[3] = s->oldrowoffset;
        p[4] = s->oldgametic == gametic - 1;
        p[5] = texturetranslation[s->toptexture];
        p[6] = texturetranslation[s->bottomtexture];
        p[7] = texturetranslation[s->midtexture];
        p[8] = s->offsetx_top;
        p[9] = s->offsety_top;
        p[10] = s->offsetx_mid;
        p[11] = s->offsety_mid;
        p[12] = s->offsetx_bottom;
        p[13] = s->offsety_bottom;
        p[14] = s->light;
        p[15] = s->tint;
        p += SIDE_STRIDE;
    }
    latte_thing_names(-1);
    int playerMobj[MAXPLAYERS];
    for (int i = 0; i < MAXPLAYERS; i++)
    {
        playerMobj[i] = -1;
    }
    int idx = 0;
    for (thinker_t *th = ThinkersReady() ? thinkercap.next : &thinkercap; th != &thinkercap; th = th->next)
    {
        if (th->function.p1 != (actionf_p1)P_MobjThinker)
        {
            continue;
        }
        mobj_t *m = (mobj_t *)th;
        p[0] = m->x;
        p[1] = m->y;
        p[2] = m->z;
        p[3] = (int)m->angle;
        p[4] = m->oldx;
        p[5] = m->oldy;
        p[6] = m->oldz;
        p[7] = (int)m->oldangle;
        p[8] = m->interp;
        p[9] = m->sprite;
        p[10] = m->frame;
        p[11] = (int)m->flags;
        p[12] = (int)m->flags2;
        p[13] = (int)m->flags_extra;
        p[14] = m->subsector ? SectorIndex(m->subsector->sector) : -1;
        p[15] = m->radius;
        p[16] = m->height;
        p[17] = m->type;
        p[18] = m->player ? (int)(m->player - players) : -1;
        p[19] = ThingTranmap(m);
        p[20] = m->tint;
        p[21] = m->tics;
        p[22] = m->floorz;
        p[23] = m->health;
        p[24] = STRICTMODE(flipcorpses) && (m->flags_extra & MFX_MIRROREDCORPSE) && !(m->flags & MF_SHOOTABLE)
                && (m->intflags & MIF_FLIP);
        p[25] = ThingTranslation(m);
        int reach = 0;
        for (const msecnode_t *n = m->touching_sectorlist; n && reach < 4; n = n->m_tnext)
        {
            if (n->m_sector != m->subsector->sector)
            {
                p[26 + reach++] = SectorIndex(n->m_sector);
            }
        }
        while (reach < 4)
        {
            p[26 + reach++] = -1;
        }
        p[30] = ThingBright(m);
        p[31] = m->latte_id;
        if (m->player && m->player->mo == m)
        {
            playerMobj[m->player - players] = idx;
        }
        p += MOBJ_STRIDE;
        idx++;
    }
    for (int i = 0; i < MAXPLAYERS; i++)
    {
        const player_t *pl = &players[i];
        memset(p, 0, PLAYER_STRIDE * sizeof(int));
        p[0] = playeringame[i] | (playeringame[i] && latte_host_steve(pl) ? 2 : 0);
        p[1] = playerMobj[i];
        p[2] = pl->viewz;
        p[3] = pl->oldviewz;
        p[4] = pl->pitch;
        p[5] = pl->oldpitch;
        p[6] = pl->recoilpitch;
        p[7] = pl->oldrecoilpitch;
        p[8] = pl->fixedcolormap;
        p[9] = pl->extralight;
        p[10] = pl->health;
        p[11] = pl->armorpoints;
        p[12] = pl->readyweapon;
        p[13] = pl->centering;
        p[14] = pl->playerstate;
        p[15] = pl->damagecount;
        p[16] = pl->bonuscount;
        int owned = 0;
        for (int w = 0; w < NUMWEAPONS && w < 16; w++)
        {
            owned |= pl->weaponowned[w] ? 1 << w : 0;
        }
        unsigned keys = 0;
        for (int c = 0; c < NUMCARDS; c++)
        {
            keys |= pl->cards[c] ? 1u << c : 0;
        }
        p[31] = owned | (pl->pendingweapon & 0xFF) << 16 | (pl->armortype & 3) << 24 | (int) (keys << 26);
        for (int k = 0; k < NUMPSPRITES && k < 2; k++)
        {
            const pspdef_t *ps = &pl->psprites[k];
            int *q = p + 17 + k * 7;
            q[0] = ps->state ? ps->state->sprite : -1;
            q[1] = ps->state ? ps->state->frame : 0;
            q[2] = ps->sx2;
            q[3] = ps->sy2;
            q[4] = ps->oldsx2;
            q[5] = ps->oldsy2;
            q[6] = ps->tics;
        }
        p += PLAYER_STRIDE;
    }
    for (int i = 0; i < nskies; i++)
    {
        const sky_t *s = &levelskies[i];
        p[0] = s->type;
        p[1] = s->side ? (int)(s->side - sides) : -1;
        p[2] = s->stretchable;
        p[3] = s->vertically_scrolling;
        SkyTex(p + 4, &s->background);
        p[20] = textureheight[texturetranslation[s->background.texture]] >> FRACBITS;
        p[21] = R_GetSkyColor(s->background.texture) | SkyBottomColor(s->background.texture) << 8;
        if (s->type == SkyType_WithForeground)
        {
            SkyTex(p + 12, &s->foreground);
            p[22] = textureheight[texturetranslation[s->foreground.texture]] >> FRACBITS;
            p[23] = R_GetSkyColor(s->foreground.texture) | SkyBottomColor(s->foreground.texture) << 8;
        }
        p += SKY_STRIDE;
    }
    return need;
}

int latte_texture_size(int tex, int *wh)
{
    if (tex < 0 || tex >= numtextures)
    {
        return 0;
    }
    wh[0] = texturewidth[tex];
    wh[1] = textureheight[tex] >> FRACBITS;
    return 1;
}

static void ReadPosts(const column_t *col, int x, int w, int h, unsigned char *pixels, unsigned char *mask)
{
    int top = -1;
    while (col->topdelta != 0xff)
    {
        top = col->topdelta <= top ? top + col->topdelta : col->topdelta;
        const byte *src = (const byte *)col + 3;
        for (int y = 0; y < col->length && top + y < h; y++)
        {
            if (pixels)
            {
                pixels[(top + y) * w + x] = src[y];
            }
            mask[(top + y) * w + x] = 255;
        }
        col = (const column_t *)((const byte *)col + col->length + 4);
    }
}

int latte_texture_read(int tex, unsigned char *pixels, unsigned char *mask, int cap)
{
    if (tex < 0 || tex >= numtextures)
    {
        return -1;
    }
    const int w = texturewidth[tex], h = textureheight[tex] >> FRACBITS;
    if (cap < w * h)
    {
        return -2;
    }
    memset(mask, 0, (size_t)w * h);
    for (int x = 0; x < w; x++)
    {
        const byte *src = R_GetColumn(tex, x);
        for (int y = 0; y < h; y++)
        {
            pixels[y * w + x] = src[y];
        }
        ReadPosts((const column_t *)(R_GetColumnMasked(tex, x) - 3), x, w, h, NULL, mask);
    }
    return w * h;
}

// a cached lump keeps its tag: PU_CACHE could let a level load free it
static const patch_t *BorrowPatch(int lump)
{
    return lumpcache[lump] ? (const patch_t *)lumpcache[lump] : V_CachePatchNum(lump, PU_CACHE);
}

static const byte *BorrowFlat(int lump)
{
    return lumpcache[lump] ? (const byte *)lumpcache[lump] : V_CacheFlatNum(lump, PU_CACHE);
}

extern int firstcolormaplump;

static int ViewColormap(void)
{
    const player_t *pl = &players[displayplayer];
    if (gamestate != GS_LEVEL || !pl->mo || !pl->mo->subsector)
    {
        return 0;
    }
    const sector_t *sec = pl->mo->subsector->sector;
    int cm = 0;
    if (sec->colormap)
    {
        cm = sec->colormap;
    }
    else if (sec->heightsec != -1)
    {
        const sector_t *s = &sectors[sec->heightsec];
        cm = pl->viewz < s->interpfloorheight ? s->bottommap : pl->viewz > s->interpceilingheight ? s->topmap : s->midmap;
    }
    return cm < 0 || cm > numcolormaps ? 0 : cm;
}

int latte_colormap_count(void)
{
    return numcolormaps;
}

int latte_colormap_read(int index, unsigned char *dst, int cap)
{
    if (index < 0 || index >= numcolormaps || !dst)
    {
        return -1;
    }
    const int lump = index == 0 ? W_GetNumForName("COLORMAP") : firstcolormaplump + index;
    const int len = MIN(W_LumpLength(lump), cap);
    memcpy(dst, colormaps[index], (size_t)len);
    return len;
}

int latte_colormap_serial(void)
{
    static byte seen[256];
    static int serial, primed;
    if (!colormaps || !colormaps[0])
    {
        return 0;
    }
    const byte *row = colormaps[0] + 256 * INVERSECOLORMAP;
    if (!primed || memcmp(row, seen, 256))
    {
        serial += primed;
        primed = 1;
        memcpy(seen, row, 256);
    }
    return serial;
}

// r_swirl.c R_DistortedFlat
int latte_swirl_read(unsigned char *dst, int cap)
{
    if (!dst || cap < 65536)
    {
        return -1;
    }
    for (int i = 0; i < 256; i++)
    {
        for (int c = 0; c < 64; c++)
        {
            unsigned char *q = dst + (i * 64 + c) * 4;
            q[0] = 2 + ((finesine[(c * (FINEANGLES / 64) + i * 32 * 5 + 900) & FINEMASK] * 2) >> FRACBITS);
            q[1] = 2 + ((finesine[(c * (FINEANGLES / 32) + i * 32 * 4 + 300) & FINEMASK] * 2) >> FRACBITS);
            q[2] = 2 + ((finesine[(c * (FINEANGLES / 64) + i * 32 * 3 + 700) & FINEMASK] * 2) >> FRACBITS);
            q[3] = 2 + ((finesine[(c * (FINEANGLES / 32) + i * 32 * 4 + 1200) & FINEMASK] * 2) >> FRACBITS);
        }
    }
    return 65536;
}

int latte_flat_read(int flat, unsigned char *pixels, int cap)
{
    if (flat < 0 || flat >= numflats || cap < 4096)
    {
        return -1;
    }
    const int lump = firstflat + flat;
    const byte *src = BorrowFlat(lump);
    const int len = V_LumpSize(lump);
    memset(pixels, 0, 4096);
    memcpy(pixels, src, MIN(len, 4096));
    return 4096;
}

#define FRAME_RECORD 17

static int SpriteFrames(void)
{
    int n = 0;
    for (int i = 0; i < num_sprites; i++)
    {
        n += sprites[i].numframes;
    }
    return n;
}

int latte_export_sprites(int *buf, int cap)
{
    const int need = 4 + num_sprites * 2 + SpriteFrames() * FRAME_RECORD + numspritelumps * 3;
    if (!buf || cap < need)
    {
        return need;
    }
    int *p = buf;
    *p++ = 0x4C545350;
    *p++ = num_sprites;
    *p++ = numspritelumps;
    *p++ = firstspritelump;
    int first = 0;
    for (int i = 0; i < num_sprites; i++)
    {
        *p++ = sprites[i].numframes;
        *p++ = first;
        first += sprites[i].numframes;
    }
    for (int i = 0; i < num_sprites; i++)
    {
        for (int f = 0; f < sprites[i].numframes; f++)
        {
            const spriteframe_t *fr = &sprites[i].spriteframes[f];
            *p++ = fr->rotate;
            for (int r = 0; r < 8; r++)
            {
                *p++ = fr->lump[r];
            }
            for (int r = 0; r < 8; r++)
            {
                *p++ = fr->flip[r];
            }
        }
    }
    for (int i = 0; i < numspritelumps; i++)
    {
        *p++ = spritewidth[i];
        *p++ = spriteoffset[i];
        *p++ = spritetopoffset[i];
    }
    return need;
}

int latte_patch_size(int lump, int *out)
{
    if (lump < 0 || lump >= numlumps)
    {
        return 0;
    }
    const patch_t *patch = BorrowPatch(lump);
    out[0] = SHORT(patch->width);
    out[1] = SHORT(patch->height);
    out[2] = SHORT(patch->leftoffset);
    out[3] = SHORT(patch->topoffset);
    return 1;
}

int latte_patch_read(int lump, unsigned char *pixels, unsigned char *mask, int cap)
{
    if (lump < 0 || lump >= numlumps)
    {
        return -1;
    }
    const patch_t *patch = BorrowPatch(lump);
    const int w = SHORT(patch->width), h = SHORT(patch->height);
    if (w <= 0 || h <= 0 || cap < w * h)
    {
        return -2;
    }
    memset(pixels, 0, (size_t)w * h);
    memset(mask, 0, (size_t)w * h);
    for (int x = 0; x < w; x++)
    {
        ReadPosts((const column_t *)((const byte *)patch + LONG(patch->columnofs[x])), x, w, h, pixels, mask);
    }
    return w * h;
}

int latte_view_camera(int *out)
{
    if (gamestate != GS_LEVEL || !players[displayplayer].mo)
    {
        return -1;
    }
    out[0] = viewx;
    out[1] = viewy;
    out[2] = viewz;
    out[3] = (int)viewangle;
    out[4] = viewwidth;
    out[5] = viewheight;
    out[6] = viewwindowx;
    out[7] = viewwindowy;
    out[8] = centerx;
    out[9] = centery;
    out[10] = projection;
    out[11] = extralight;
    out[12] = fixedcolormap ? players[displayplayer].fixedcolormap : -1;
    out[13] = (int)(players[displayplayer].mo->subsector->sector - sectors);
    return 14;
}

int latte_hud_text(int *out, int cap)
{
    if (!out || cap < 8)
    {
        return 8;
    }
    const sbarelem_t *m = st_msg_elem;
    out[0] = (m && m->enabled) ? m->height : 0;
    out[1] = message_centered;
    out[2] = chat_on;
    out[3] = video.unscaledw;
    out[4] = video.deltaw;
    out[5] = st_wide_shift;
    out[6] = stcfnt ? stcfnt->maxheight : 8;
    out[7] = gamemode == commercial;
    return 8;
}

int latte_color_range_read(int cr, unsigned char *dst, int cap)
{
    if (cr < 0 || cr >= CR_NONE || !dst || cap < 256 || !colrngs[cr])
    {
        return -1;
    }
    memcpy(dst, colrngs[cr], 256);
    return 256;
}

// PITCH_NONE and no SFX_Random sounds: the chat sound makes no random draws
void latte_chat_sound(void)
{
    const int id = gamemode == commercial ? sfx_radio : sfx_tink;
    if (!(S_sfx[id].flags & SFX_Random))
    {
        S_StartSoundPitch(NULL, id, PITCH_NONE);
    }
}
