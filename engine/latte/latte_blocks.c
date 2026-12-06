#include <limits.h>
#include <stdlib.h>
#include <string.h>

#include "latte_api.h"

#include "doomstat.h"
#include "m_bbox.h"
#include "m_fixed.h"
#include "p_maputl.h"
#include "p_mobj.h"
#include "p_setup.h"
#include "r_defs.h"
#include "r_main.h"

#define CELL_BITS (FRACBITS + 6)
#define CELL ((double)(1 << CELL_BITS))
#define BUCKETS 16384
#define STEP (24 * FRACUNIT)
#define DIRTY_MAX 64
#define SUPPORT_MAX 64
#define CROSS_MAX 16
#define LIFT_MAX 16
#define CLEAR 256

extern int latte_level_epoch, latte_blast_now;
extern boolean latte_host_barred(void);
extern boolean latte_replay_steve_playing(void);
extern int latte_replay_recording(void);
extern int latte_rules(void);
extern void latte_replay_put(int kind, const int *v, int n);
extern boolean latte_query_move(mobj_t *thing, fixed_t x, fixed_t y);
extern void latte_query_heights(fixed_t *floorz, fixed_t *ceilingz);

typedef struct
{
    fixed_t v[LATTE_BOX_INTS];
    int key[3];
    int flags;
    int knext;
} gbox_t;

typedef struct
{
    int cx, cy, box, next;
} gnode_t;

static gbox_t *boxes;
static int box_cap, box_top, box_free = -1;
static gnode_t *nodes;
static int node_cap, node_top, node_free = -1;
static int cell_head[BUCKETS], key_head[BUCKETS];
static boolean made, grid_shaped;
static int grid_n, hide_n, grid_epoch = -1;
static fixed_t grid_min[2], grid_max[2];
static fixed_t dirty[DIRTY_MAX][4];
static int dirty_n, dirty_time, dirty_epoch;
static boolean dirty_all;
static int *journal;
static int journal_len, journal_cap;

static void Reset(void)
{
    made = true;
    box_top = node_top = grid_n = hide_n = 0;
    box_free = node_free = -1;
    memset(cell_head, -1, sizeof(cell_head));
    memset(key_head, -1, sizeof(key_head));
    grid_min[0] = grid_min[1] = INT_MAX;
    grid_max[0] = grid_max[1] = INT_MIN;
}

static unsigned CellHash(int cx, int cy)
{
    return ((unsigned)cx * 73856093u ^ (unsigned)cy * 19349663u) & (BUCKETS - 1);
}

static unsigned KeyHash(const int *k)
{
    return ((unsigned)k[0] * 73856093u ^ (unsigned)k[1] * 19349663u ^ (unsigned)k[2] * 83492791u) & (BUCKETS - 1);
}

static int CellOf(fixed_t v)
{
    return v >> CELL_BITS;
}

static boolean SameKey(const int *a, const int *b)
{
    return a[0] == b[0] && a[1] == b[1] && a[2] == b[2];
}

static void Dirty(const fixed_t *v)
{
    if (dirty_time != leveltime || dirty_epoch != latte_level_epoch)
    {
        dirty_n = 0;
        dirty_all = false;
        dirty_time = leveltime;
        dirty_epoch = latte_level_epoch;
    }
    if (!v || dirty_n == DIRTY_MAX)
    {
        dirty_all = true;
        dirty_n = MAX(dirty_n, 1);
        return;
    }
    memcpy(dirty[dirty_n++], v, sizeof(dirty[0]));
}

static void Journal(int flags, const int *key, const int *v, int n)
{
    if (!latte_replay_recording())
    {
        return;
    }
    const int ints = 5 + n * LATTE_BOX_INTS;
    if (journal_len + 1 + ints > journal_cap)
    {
        const int cap = MAX(journal_len + 1 + ints, journal_cap * 2 + 1024);
        int *grown = realloc(journal, sizeof(int) * cap);
        if (!grown)
        {
            return;
        }
        journal = grown;
        journal_cap = cap;
    }
    int *out = journal + journal_len;
    out[0] = ints;
    out[1] = flags;
    out[2] = key ? key[0] : 0;
    out[3] = key ? key[1] : 0;
    out[4] = key ? key[2] : 0;
    out[5] = n;
    if (n > 0)
    {
        memcpy(out + 6, v, sizeof(int) * n * LATTE_BOX_INTS);
    }
    journal_len += 1 + ints;
}

static void Unlink(int index)
{
    const gbox_t *b = &boxes[index];
    for (int cx = CellOf(b->v[0]); cx <= CellOf(b->v[2]); cx++)
    {
        for (int cy = CellOf(b->v[1]); cy <= CellOf(b->v[3]); cy++)
        {
            int *link = &cell_head[CellHash(cx, cy)];
            while (*link >= 0 && (nodes[*link].box != index || nodes[*link].cx != cx || nodes[*link].cy != cy))
            {
                link = &nodes[*link].next;
            }
            if (*link >= 0)
            {
                const int node = *link;
                *link = nodes[node].next;
                nodes[node].next = node_free;
                node_free = node;
            }
        }
    }
}

static void Remove(const int *key)
{
    int *link = &key_head[KeyHash(key)];
    while (*link >= 0)
    {
        const int index = *link;
        gbox_t *b = &boxes[index];
        if (!SameKey(b->key, key))
        {
            link = &b->knext;
            continue;
        }
        Unlink(index);
        Dirty(b->v);
        grid_n--;
        hide_n -= (b->flags & LATTE_BLOCK_HIDES) != 0;
        *link = b->knext;
        b->knext = box_free;
        box_free = index;
    }
}

static void Add(const int *key, int flags, const fixed_t *v)
{
    const int span = (CellOf(v[2]) - CellOf(v[0]) + 1) * (CellOf(v[3]) - CellOf(v[1]) + 1);
    if (v[0] >= v[2] || v[1] >= v[3] || v[4] >= v[5] || CellOf(v[2]) - CellOf(v[0]) > 3 || CellOf(v[3]) - CellOf(v[1]) > 3)
    {
        return;
    }
    if (node_top + span > node_cap)
    {
        const int cap = MAX(node_cap * 2 + 256, node_top + span);
        gnode_t *grown = realloc(nodes, sizeof(*nodes) * cap);
        if (!grown)
        {
            return;
        }
        nodes = grown;
        node_cap = cap;
    }
    int index = box_free;
    if (index >= 0)
    {
        box_free = boxes[index].knext;
    }
    else
    {
        if (box_top == box_cap)
        {
            const int cap = box_cap * 2 + 256;
            gbox_t *grown = realloc(boxes, sizeof(*boxes) * cap);
            if (!grown)
            {
                return;
            }
            boxes = grown;
            box_cap = cap;
        }
        index = box_top++;
    }
    gbox_t *b = &boxes[index];
    memcpy(b->v, v, sizeof(b->v));
    memcpy(b->key, key, sizeof(b->key));
    b->flags = flags;
    const unsigned kh = KeyHash(key);
    b->knext = key_head[kh];
    key_head[kh] = index;
    for (int cx = CellOf(v[0]); cx <= CellOf(v[2]); cx++)
    {
        for (int cy = CellOf(v[1]); cy <= CellOf(v[3]); cy++)
        {
            int node = node_free;
            if (node >= 0)
            {
                node_free = nodes[node].next;
            }
            else
            {
                node = node_top++;
            }
            const unsigned ch = CellHash(cx, cy);
            nodes[node].cx = cx;
            nodes[node].cy = cy;
            nodes[node].box = index;
            nodes[node].next = cell_head[ch];
            cell_head[ch] = node;
        }
    }
    grid_min[0] = MIN(grid_min[0], v[0]);
    grid_min[1] = MIN(grid_min[1], v[1]);
    grid_max[0] = MAX(grid_max[0], v[2]);
    grid_max[1] = MAX(grid_max[1], v[3]);
    grid_n++;
    hide_n += (flags & LATTE_BLOCK_HIDES) != 0;
    Dirty(v);
}

static void Clear(int epoch)
{
    if (!made || grid_n > 0)
    {
        Reset();
        Journal(CLEAR, NULL, NULL, 0);
        Dirty(NULL);
    }
    grid_epoch = epoch;
}

static void Set(int epoch, const int *key, int flags, const int *v, int n)
{
    if (!made || epoch != grid_epoch)
    {
        Clear(epoch);
    }
    n = v ? CLAMP(n, 0, LATTE_BLOCK_BOXES) : 0;
    flags &= LATTE_BLOCK_HIDES;
    Remove(key);
    for (int i = 0; i < n; i++)
    {
        Add(key, flags, v + i * LATTE_BOX_INTS);
    }
    Journal(flags, key, v, n);
}

int latte_set_block(int epoch, int x, int y, int z, int flags, const int *v, int n)
{
    if (latte_replay_steve_playing() || epoch != latte_level_epoch)
    {
        return -1;
    }
    const int key[3] = {x, y, z};
    Set(epoch, key, flags, v, n);
    return grid_n;
}

int latte_clear_blocks(int epoch)
{
    if (latte_replay_steve_playing() || epoch != latte_level_epoch)
    {
        return -1;
    }
    Clear(epoch);
    return 0;
}

void latte_blocks_restart(void)
{
    if (!made || grid_n > 0)
    {
        Reset();
    }
    grid_epoch = latte_level_epoch;
}

// rec: flags, key, n, boxes; CLEAR alone empties the map
void latte_blocks_replay(const int *rec, int ints)
{
    if (ints < 5)
    {
        return;
    }
    if (rec[0] & CLEAR)
    {
        latte_blocks_restart();
        Dirty(NULL);
        return;
    }
    const int n = CLAMP(rec[4], 0, MIN(LATTE_BLOCK_BOXES, (ints - 5) / LATTE_BOX_INTS));
    Set(latte_level_epoch, rec + 1, rec[0], rec + 5, n);
}


void latte_blocks_quiet(void)
{
    dirty_n = 0;
    dirty_all = false;
}

void latte_blocks_written(boolean first)
{
    if (made && grid_epoch != latte_level_epoch && (grid_n > 0 || journal_len > 0))
    {
        journal_len = 0;
        Reset();
        Journal(CLEAR, NULL, NULL, 0);
        Dirty(NULL);
        grid_epoch = latte_level_epoch;
    }
    if (first)
    {
        if (!made || grid_epoch != latte_level_epoch)
        {
            Reset();
            grid_epoch = latte_level_epoch;
        }
        journal_len = 0;
        Journal(CLEAR, NULL, NULL, 0);
        Dirty(NULL);
        for (int h = 0; made && grid_epoch == latte_level_epoch && h < BUCKETS; h++)
        {
            for (int i = key_head[h]; i >= 0; i = boxes[i].knext)
            {
                boolean seen = false;
                for (int j = key_head[h]; j != i && !seen; j = boxes[j].knext)
                {
                    seen = SameKey(boxes[j].key, boxes[i].key);
                }
                if (seen)
                {
                    continue;
                }
                int v[LATTE_BLOCK_BOXES * LATTE_BOX_INTS], n = 0;
                for (int j = i; j >= 0; j = boxes[j].knext)
                {
                    if (SameKey(boxes[j].key, boxes[i].key) && n < LATTE_BLOCK_BOXES)
                    {
                        memcpy(v + n++ * LATTE_BOX_INTS, boxes[j].v, sizeof(boxes[j].v));
                    }
                }
                Journal(boxes[i].flags, boxes[i].key, v, n);
            }
        }
    }
    for (int at = 0; at < journal_len; at += 1 + journal[at])
    {
        latte_replay_put(LATTE_REC_BLOCK, journal + at + 1, journal[at]);
    }
    journal_len = 0;
}

static boolean Counts(void)
{
    return grid_n > 0 && grid_epoch == latte_level_epoch && gamestate == GS_LEVEL && !netgame && !latte_host_barred()
        && latte_rules() >= 1;
}

// DOOM's 16 by 56 is Minecraft's 0.3 by 1.8 blocks
static fixed_t Radius(const mobj_t *thing)
{
    return (fixed_t)((long long)thing->radius * 3 / 5);
}

static fixed_t Height(const mobj_t *thing)
{
    return (fixed_t)((long long)thing->height * 6 / 7);
}

static boolean Over(const fixed_t *v, fixed_t x, fixed_t y, fixed_t r)
{
    return (long long)x + r > v[0] && (long long)x - r < v[2] && (long long)y + r > v[1] && (long long)y - r < v[3];
}

static long long Overlap(const fixed_t *v, fixed_t x, fixed_t y, fixed_t r)
{
    const long long w = MIN((long long)v[2], (long long)x + r) - MAX((long long)v[0], (long long)x - r);
    const long long h = MIN((long long)v[3], (long long)y + r) - MAX((long long)v[1], (long long)y - r);
    return w > 0 && h > 0 ? w * h : 0;
}

static int Cuts(long long *at, long long lo, long long hi, const int *support, int n, int k)
{
    int c = 0;
    at[c++] = lo;
    at[c++] = hi;
    for (int i = 0; i < n; i++)
    {
        for (int e = 0; e < 2; e++)
        {
            const long long v = boxes[support[i]].v[k + 2 * e];
            if (v > lo && v < hi)
            {
                at[c++] = v;
            }
        }
    }
    for (int i = 1; i < c; i++)
    {
        for (int j = i; j > 0 && at[j - 1] > at[j]; j--)
        {
            const long long t = at[j];
            at[j] = at[j - 1];
            at[j - 1] = t;
        }
    }
    int u = 0;
    for (int i = 0; i < c; i++)
    {
        if (!u || at[i] != at[u - 1])
        {
            at[u++] = at[i];
        }
    }
    return u;
}

static boolean Within(const fixed_t *a, const fixed_t *b)
{
    return a[0] >= b[0] && a[2] <= b[2] && a[1] >= b[1] && a[3] <= b[3];
}

static int Support(int *support, int n, int b, boolean *many)
{
    const fixed_t *v = boxes[b].v;
    boolean deep = false;
    for (int k = 0; k < n; k++)
    {
        const fixed_t *s = boxes[support[k]].v;
        if (support[k] == b || (!deep && s[5] >= v[5] && Within(v, s)))
        {
            return n;
        }
    }
    int kept = 0;
    for (int k = 0; k < n; k++)
    {
        const fixed_t *s = boxes[support[k]].v;
        if (deep || s[5] > v[5] || !Within(s, v))
        {
            support[kept++] = support[k];
        }
    }
    if (kept == SUPPORT_MAX)
    {
        *many = true;
        return kept;
    }
    support[kept++] = b;
    return kept;
}

static line_t *cross[CROSS_MAX];
static int cross_n;
static boolean cross_many;
static fixed_t cross_box[4];

static void Interior(fixed_t *box, long long x0, long long y0, long long x1, long long y1)
{
    box[BOXLEFT] = (fixed_t)CLAMP(x0 + 1, (long long)INT_MIN, (long long)INT_MAX);
    box[BOXRIGHT] = (fixed_t)CLAMP(x1 - 1, (long long)INT_MIN, (long long)INT_MAX);
    box[BOXBOTTOM] = (fixed_t)CLAMP(y0 + 1, (long long)INT_MIN, (long long)INT_MAX);
    box[BOXTOP] = (fixed_t)CLAMP(y1 - 1, (long long)INT_MIN, (long long)INT_MAX);
}

static boolean Crossing(fixed_t *box, line_t *ld)
{
    return box[BOXRIGHT] > ld->bbox[BOXLEFT] && box[BOXLEFT] < ld->bbox[BOXRIGHT] && box[BOXTOP] > ld->bbox[BOXBOTTOM]
        && box[BOXBOTTOM] < ld->bbox[BOXTOP] && P_BoxOnLineSide(box, ld) == -1;
}

static boolean CrossLine(line_t *ld)
{
    if (!ld->backsector || !Crossing(cross_box, ld))
    {
        return true;
    }
    if (cross_n == CROSS_MAX)
    {
        cross_many = true;
        return false;
    }
    cross[cross_n++] = ld;
    return true;
}

static void Lines(long long x0, long long y0, long long x1, long long y1)
{
    Interior(cross_box, x0, y0, x1, y1);
    cross_n = 0;
    cross_many = false;
    const int xl = (cross_box[BOXLEFT] - bmaporgx) >> MAPBLOCKSHIFT, xh = (cross_box[BOXRIGHT] - bmaporgx) >> MAPBLOCKSHIFT;
    const int yl = (cross_box[BOXBOTTOM] - bmaporgy) >> MAPBLOCKSHIFT, yh = (cross_box[BOXTOP] - bmaporgy) >> MAPBLOCKSHIFT;
    validcount++;
    for (int bx = xl; bx <= xh && !cross_many; bx++)
    {
        for (int by = yl; by <= yh && !cross_many; by++)
        {
            P_BlockLinesIterator(bx, by, CrossLine);
        }
    }
}

static fixed_t DoomFloor(long long x0, long long y0, long long x1, long long y1)
{
    fixed_t low = R_PointInSubsector((fixed_t)((x0 + x1) / 2), (fixed_t)((y0 + y1) / 2))->sector->floorheight;
    if (x1 - x0 > 2 && y1 - y0 > 2)
    {
        fixed_t box[4];
        Interior(box, x0, y0, x1, y1);
        for (int i = 0; i < cross_n; i++)
        {
            if (Crossing(box, cross[i]))
            {
                low = MIN(low, MIN(cross[i]->frontsector->floorheight, cross[i]->backsector->floorheight));
            }
        }
    }
    return low;
}

// INT_MIN: unknown
static fixed_t Lowest(const int *support, int n, fixed_t x, fixed_t y, fixed_t r)
{
    long long xs[2 * SUPPORT_MAX + 2], ys[2 * SUPPORT_MAX + 2];
    const long long x0 = (long long)x - r, x1 = (long long)x + r, y0 = (long long)y - r, y1 = (long long)y + r;
    const int nx = Cuts(xs, x0, x1, support, n, 0), ny = Cuts(ys, y0, y1, support, n, 1);
    Lines(x0, y0, x1, y1);
    if (cross_many)
    {
        return INT_MIN;
    }
    const fixed_t flat = R_PointInSubsector(x, y)->sector->floorheight;
    fixed_t low = INT_MAX;
    for (int i = 0; i + 1 < nx; i++)
    {
        const long long mx2 = xs[i] + xs[i + 1];
        for (int j = 0; j + 1 < ny; j++)
        {
            const long long my2 = ys[j] + ys[j + 1];
            fixed_t best = INT_MIN;
            for (int k = 0; k < n; k++)
            {
                const fixed_t *v = boxes[support[k]].v;
                if (2LL * v[0] < mx2 && mx2 < 2LL * v[2] && 2LL * v[1] < my2 && my2 < 2LL * v[3])
                {
                    best = MAX(best, v[5]);
                }
            }
            const fixed_t doom = cross_n ? DoomFloor(xs[i], ys[j], xs[i + 1], ys[j + 1]) : flat;
            low = MIN(low, MAX(best, doom));
        }
    }
    return low == INT_MAX ? INT_MIN : low;
}

static void MissileHeights(const mobj_t *mo, fixed_t x, fixed_t y, fixed_t *floorz, fixed_t *ceilingz)
{
    const fixed_t r = mo->radius;
    if ((long long)x + r <= grid_min[0] || (long long)x - r >= grid_max[0] || (long long)y + r <= grid_min[1]
        || (long long)y - r >= grid_max[1])
    {
        return;
    }
    const long long top = (long long)mo->z + mo->height;
    fixed_t f = *floorz, c = *ceilingz;
    for (int cx = CellOf(x - r); cx <= CellOf(x + r); cx++)
    {
        for (int cy = CellOf(y - r); cy <= CellOf(y + r); cy++)
        {
            for (int node = cell_head[CellHash(cx, cy)]; node >= 0; node = nodes[node].next)
            {
                const fixed_t *v = boxes[nodes[node].box].v;
                if (nodes[node].cx != cx || nodes[node].cy != cy || !Over(v, x, y, r))
                {
                    continue;
                }
                if (v[5] <= mo->z)
                {
                    f = MAX(f, v[5]);
                }
                else if (v[4] >= top)
                {
                    c = MIN(c, v[4]);
                }
            }
        }
    }
    grid_shaped |= f != *floorz || c != *ceilingz;
    *floorz = f;
    *ceilingz = c;
}

void latte_grid_heights(const mobj_t *thing, fixed_t x, fixed_t y, fixed_t *floorz, fixed_t *ceilingz, fixed_t *dropoffz)
{
    if (thing->player || !Counts())
    {
        return;
    }
    if (thing->flags & MF_MISSILE)
    {
        MissileHeights(thing, x, y, floorz, ceilingz);
        return;
    }
    const fixed_t r = Radius(thing), h = Height(thing), whole = MAX(thing->radius, r);
    const long long top = (long long)thing->z + h, step = (long long)thing->z + STEP, lift = (long long)thing->height - h;
    if ((long long)x + whole <= grid_min[0] || (long long)x - whole >= grid_max[0] || (long long)y + whole <= grid_min[1]
        || (long long)y - whole >= grid_max[1])
    {
        return;
    }
    fixed_t f = *floorz, c = *ceilingz, walls = INT_MIN, under = INT_MAX;
    int support[SUPPORT_MAX], ns = 0;
    boolean many = false, near = false, over = false;
    for (int cx = CellOf(x - whole); cx <= CellOf(x + whole); cx++)
    {
        for (int cy = CellOf(y - whole); cy <= CellOf(y + whole); cy++)
        {
            for (int node = cell_head[CellHash(cx, cy)]; node >= 0; node = nodes[node].next)
            {
                const int b = nodes[node].box;
                const fixed_t *v = boxes[b].v;
                if (nodes[node].cx != cx || nodes[node].cy != cy || !Over(v, x, y, whole))
                {
                    continue;
                }
                near |= v[4] < top && v[5] <= step;
                if (!Over(v, x, y, r))
                {
                    continue;
                }
                if (v[4] >= top)
                {
                    c = (fixed_t)MIN(v[4] + lift, (long long)c);
                }
                else if (v[5] <= step)
                {
                    f = MAX(v[5], f);
                    ns = Support(support, ns, b, &many);
                }
                else if (Overlap(v, x, y, r) <= Overlap(v, thing->x, thing->y, r)
                )
                {
                    continue;
                }
                else
                {
                    walls = MAX(walls, v[5]);
                    under = MIN(under, v[4]);
                    over |= v[4] <= thing->z;
                }
            }
        }
    }
    boolean gap = walls != INT_MIN && (thing->flags & MF_FLOAT) && !over && (long long)under - f >= h;
    if (gap)
    {
        c = (fixed_t)MIN(under + lift, (long long)c);
    }
    else
    {
        f = MAX(walls, f);
    }
    grid_shaped |= f != *floorz || c != *ceilingz;
    *floorz = f;
    *ceilingz = c;
    boolean ask = near;
    if (ask)
    {
        const fixed_t low = Lowest(support, ns, x, y, r);
        if (low != INT_MIN && low > *dropoffz)
        {
            *dropoffz = low;
        }
    }
}

static boolean OnBlock(const mobj_t *mo)
{
    if (mo->player || !Counts())
    {
        return false;
    }
    const fixed_t r = Radius(mo);
    for (int cx = CellOf(mo->x - r); cx <= CellOf(mo->x + r); cx++)
    {
        for (int cy = CellOf(mo->y - r); cy <= CellOf(mo->y + r); cy++)
        {
            for (int node = cell_head[CellHash(cx, cy)]; node >= 0; node = nodes[node].next)
            {
                const fixed_t *v = boxes[nodes[node].box].v;
                if (nodes[node].cx == cx && nodes[node].cy == cy && v[5] == mo->floorz && Over(v, mo->x, mo->y, r))
                {
                    return true;
                }
            }
        }
    }
    return false;
}

boolean latte_grid_floor(const mobj_t *mo)
{
    return OnBlock(mo);
}

boolean latte_grid_above(const mobj_t *mo)
{
    return mo->floorz > mo->subsector->sector->floorheight && OnBlock(mo);
}

void latte_grid_body(const mobj_t *mo, fixed_t *radius, fixed_t *height)
{
    boolean full = mo->player != NULL;
    *radius = full ? mo->radius : Radius(mo);
    *height = full ? mo->height : Height(mo);
}

void latte_grid_drop(mobj_t *mo, const mobj_t *from)
{
    if (!Counts() || from->z <= mo->z)
    {
        return;
    }
    mo->z = from->z;
    latte_grid_heights(mo, mo->x, mo->y, &mo->floorz, &mo->ceilingz, &mo->dropoffz);
    mo->z = mo->floorz;
}

// 2: no hit; leaving a box it starts in is free, running along a face is not
static double Ray(fixed_t x0, fixed_t y0, fixed_t z0, fixed_t x1, fixed_t y1, fixed_t z1, int mask)
{
    if (MAX(x0, x1) <= grid_min[0] || MIN(x0, x1) >= grid_max[0] || MAX(y0, y1) <= grid_min[1] || MIN(y0, y1) >= grid_max[1])
    {
        return 2;
    }
    const double p[3] = {x0, y0, z0}, d[3] = {(double)x1 - x0, (double)y1 - y0, (double)z1 - z0};
    const int sx = d[0] > 0 ? 1 : -1, sy = d[1] > 0 ? 1 : -1;
    const int ex = CellOf(x1), ey = CellOf(y1);
    int cx = CellOf(x0), cy = CellOf(y0);
    double tx = d[0] == 0 ? 3 : ((cx + (sx > 0)) * CELL - p[0]) / d[0];
    double ty = d[1] == 0 ? 3 : ((cy + (sy > 0)) * CELL - p[1]) / d[1];
    const double dtx = d[0] == 0 ? 0 : CELL / (d[0] * sx), dty = d[1] == 0 ? 0 : CELL / (d[1] * sy);
    double first = 2;
    for (int guard = 0; guard < 8192; guard++)
    {
        for (int node = cell_head[CellHash(cx, cy)]; node >= 0; node = nodes[node].next)
        {
            const gbox_t *b = &boxes[nodes[node].box];
            if (nodes[node].cx != cx || nodes[node].cy != cy || (mask && !(b->flags & mask)))
            {
                continue;
            }
            const double mn[3] = {b->v[0], b->v[1], b->v[4]}, mx[3] = {b->v[2], b->v[3], b->v[5]};
            if (p[0] > mn[0] && p[0] < mx[0] && p[1] > mn[1] && p[1] < mx[1] && p[2] > mn[2] && p[2] < mx[2])
            {
                continue;
            }
            double lo = 0, hi = 1;
            for (int k = 0; k < 3 && lo < hi; k++)
            {
                if (d[k] == 0)
                {
                    hi = p[k] < mn[k] || p[k] > mx[k] ? 0 : hi;
                    continue;
                }
                const double t1 = (mn[k] - p[k]) / d[k], t2 = (mx[k] - p[k]) / d[k];
                lo = MAX(MIN(t1, t2), lo);
                hi = MIN(MAX(t1, t2), hi);
            }
            first = lo < hi && lo < first ? lo : first;
        }
        const double leave = MIN(tx, ty);
        if (first <= leave || leave > 1 || (cx == ex && cy == ey))
        {
            break;
        }
        if (tx < ty)
        {
            cx += sx;
            tx += dtx;
        }
        else
        {
            cy += sy;
            ty += dty;
        }
    }
    return first;
}

fixed_t latte_grid_cover(fixed_t x0, fixed_t y0, fixed_t z0, fixed_t x1, fixed_t y1, fixed_t z1)
{
    if (!Counts())
    {
        return INT_MAX;
    }
    const double first = Ray(x0, y0, z0, x1, y1, z1, 0);
    if (first > 1)
    {
        return INT_MAX;
    }
    return (fixed_t)(first * FRACUNIT);
}

boolean latte_grid_hit(const mobj_t *mo, fixed_t x, fixed_t y)
{
    if (!Counts())
    {
        return false;
    }
    const fixed_t r = mo->radius;
    for (int cx = CellOf(x - r); cx <= CellOf(x + r); cx++)
    {
        for (int cy = CellOf(y - r); cy <= CellOf(y + r); cy++)
        {
            for (int node = cell_head[CellHash(cx, cy)]; node >= 0; node = nodes[node].next)
            {
                const fixed_t *v = boxes[nodes[node].box].v;
                if (nodes[node].cx == cx && nodes[node].cy == cy && v[4] < (long long)mo->z + mo->height && v[5] > mo->z
                    && Over(v, x, y, r))
                {
                    return true;
                }
            }
        }
    }
    return false;
}

static boolean Walled(const mobj_t *t1, const mobj_t *t2, int mask)
{
    const fixed_t z0 = t1->z + t1->height - (t1->height >> 2);
    for (int i = 0; i < 3; i++)
    {
        const fixed_t z1 = t2->z + (fixed_t)((long long)t2->height * (1 + 3 * i) / 8);
        if (Ray(t1->x, t1->y, z0, t2->x, t2->y, z1, mask) > 1)
        {
            return false;
        }
    }
    return true;
}

boolean latte_grid_hides(const mobj_t *t1, const mobj_t *t2)
{
    if (latte_blast_now || !hide_n || !Counts())
    {
        return false;
    }
    if (!Walled(t1, t2, LATTE_BLOCK_HIDES))
    {
        return false;
    }
    return true;
}

boolean latte_grid_spit(const mobj_t *actor, fixed_t x, fixed_t y, fixed_t z, fixed_t radius, fixed_t height)
{
    if (!Counts())
    {
        return false;
    }
    const fixed_t r = (fixed_t)((long long)radius * 3 / 5), h = (fixed_t)((long long)height * 6 / 7), mid = z + h / 2;
    if (Ray(actor->x, actor->y, mid, x, y, mid, 0) <= 1)
    {
        return true;
    }
    for (int cx = CellOf(x - r); cx <= CellOf(x + r); cx++)
    {
        for (int cy = CellOf(y - r); cy <= CellOf(y + r); cy++)
        {
            for (int node = cell_head[CellHash(cx, cy)]; node >= 0; node = nodes[node].next)
            {
                const fixed_t *v = boxes[nodes[node].box].v;
                if (nodes[node].cx == cx && nodes[node].cy == cy && v[4] < (long long)z + h && v[5] > z && Over(v, x, y, r))
                {
                    return true;
                }
            }
        }
    }
    return false;
}

boolean latte_grid_walls(const mobj_t *t1, const mobj_t *t2)
{
    if (!Counts())
    {
        return false;
    }
    if (!Walled(t1, t2, 0))
    {
        return false;
    }
    return true;
}

static void Refresh(mobj_t *mo)
{
    boolean near = dirty_all;
    for (int i = 0; i < dirty_n && !near; i++)
    {
        near = Over(dirty[i], mo->x, mo->y, mo->radius);
    }
    if (!near)
    {
        return;
    }
    // unshaped things keep their heights: stock's may differ from their spawn heights
    grid_shaped = false;
    if (latte_query_move(mo, mo->x, mo->y))
    {
        fixed_t f, c;
        latte_query_heights(&f, &c);
        mo->floorz = grid_shaped || f < mo->floorz ? f : mo->floorz;
        mo->ceilingz = grid_shaped || c > mo->ceilingz ? c : mo->ceilingz;
    }
}

static void Lift(mobj_t *mo)
{
    const fixed_t r = Radius(mo);
    if ((long long)mo->x + r <= grid_min[0] || (long long)mo->x - r >= grid_max[0] || (long long)mo->y + r <= grid_min[1]
        || (long long)mo->y - r >= grid_max[1])
    {
        return;
    }
    long long z = mo->z;
    for (int pass = 0; pass < LIFT_MAX; pass++)
    {
        long long up = z;
        for (int cx = CellOf(mo->x - r); cx <= CellOf(mo->x + r); cx++)
        {
            for (int cy = CellOf(mo->y - r); cy <= CellOf(mo->y + r); cy++)
            {
                for (int node = cell_head[CellHash(cx, cy)]; node >= 0; node = nodes[node].next)
                {
                    const fixed_t *v = boxes[nodes[node].box].v;
                    if (nodes[node].cx == cx && nodes[node].cy == cy && v[4] <= z && z < v[5] && Over(v, mo->x, mo->y, r))
                    {
                        up = MAX(up, (long long)v[5]);
                    }
                }
            }
        }
        if (up == z)
        {
            break;
        }
        z = up;
    }
    if (z == mo->z)
    {
        return;
    }
    const long long lift = (long long)mo->height - Height(mo);
    long long c = mo->ceilingz;
    for (int cx = CellOf(mo->x - r); cx <= CellOf(mo->x + r); cx++)
    {
        for (int cy = CellOf(mo->y - r); cy <= CellOf(mo->y + r); cy++)
        {
            for (int node = cell_head[CellHash(cx, cy)]; node >= 0; node = nodes[node].next)
            {
                const fixed_t *v = boxes[nodes[node].box].v;
                if (nodes[node].cx == cx && nodes[node].cy == cy && v[5] > z && Over(v, mo->x, mo->y, r))
                {
                    c = MIN(c, v[4] + lift);
                }
            }
        }
    }
    if (c - z < mo->height)
    {
        return;
    }
    mo->floorz = (fixed_t)MAX(z, (long long)mo->floorz);
    mo->ceilingz = (fixed_t)c;
}

void latte_grid_refresh(mobj_t *mo)
{
    if (dirty_n && (dirty_time != leveltime || dirty_epoch != latte_level_epoch || netgame || latte_host_barred()
                    || latte_rules() < 1))
    {
        latte_blocks_quiet();
    }
    if (mo->player || (mo->flags & (MF_MISSILE | MF_NOCLIP | MF_NOBLOCKMAP)))
    {
        return;
    }
    if (dirty_n)
    {
        Refresh(mo);
    }
    if (grid_n > 0 && Counts()
    )
    {
        Lift(mo);
    }
}
