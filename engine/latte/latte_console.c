#include <SDL3/SDL.h>
#include <ctype.h>
#include <stdarg.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>

#include "latte_api.h"

#include "d_event.h"
#include "d_player.h"
#include "doomstat.h"
#include "g_game.h"
#include "m_cheat.h"
#include "m_array.h"
#include "m_config.h"
#include "mn_internal.h"
#include "mn_menu.h"
#include "s_sound.h"
#include "sounds.h"

#define RING 1024
#define LINE 256
#define QUEUE 16

extern boolean latte_setup_disabled(int flags);
extern const char **latte_setup_strings(int id);
extern int latte_cheat_allowed(int when);
extern void latte_menu_quit(void);
extern boolean sendreload;
extern int latte_level_epoch;

typedef struct
{
    int serial, kind, sub, replaces;
    char text[LINE];
} console_line_t;

static console_line_t ring[RING];
static int ring_serial;
static SDL_SpinLock ring_lock;

enum { KIND_MESSAGE, KIND_SECRET, KIND_LOG, KIND_ANSWER, KIND_LEVEL };
enum { ANSWER_OK, ANSWER_REFUSED, ANSWER_BADVALUE, ANSWER_NEXTGAME, ANSWER_RESTART, ANSWER_ROW, ANSWER_HEADER };

static void Push(int kind, int sub, const char *text, boolean replace_last)
{
    char clean[LINE];
    int n = 0;
    for (const char *p = text; *p && n < LINE - 1; p++)
    {
        if (*p == '\x1b')
        {
            if (p[1])
            {
                p++;
            }
            continue;
        }
        if (*p == '\n' || *p == '\r')
        {
            continue;
        }
        clean[n++] = *p;
    }
    clean[n] = '\0';
    if (!n)
    {
        return;
    }
    SDL_LockSpinlock(&ring_lock);
    const int replaces = replace_last && ring_serial > 0 && ring[ring_serial % RING].kind == kind
                         ? ring_serial : 0;
    console_line_t *l = &ring[++ring_serial % RING];
    l->serial = ring_serial;
    l->kind = kind;
    l->sub = sub;
    l->replaces = replaces;
    memcpy(l->text, clean, (size_t)n + 1);
    SDL_UnlockSpinlock(&ring_lock);
}

static void Answer(int sub, const char *fmt, ...)
{
    char s[LINE];
    va_list v;
    va_start(v, fmt);
    vsnprintf(s, sizeof(s), fmt, v);
    va_end(v);
    Push(KIND_ANSWER, sub, s, false);
}

void latte_console_message(int player, int category, const char *fmt, const char *text)
{
    static const char *last_fmt;
    static int last_tic = -2;
    if (player != displayplayer)
    {
        return;
    }
    const boolean again = fmt && fmt == last_fmt && gametic == last_tic + 1;
    last_fmt = fmt;
    last_tic = gametic;
    Push(KIND_MESSAGE, category, text, again);
}

void latte_console_secret(const char *text)
{
    Push(KIND_SECRET, 0, text, false);
}

static char partial[LINE];
static int partial_len, partial_prio;
static SDL_SpinLock partial_lock;

static void FlushPartial(void)
{
    if (partial_len)
    {
        partial[partial_len] = '\0';
        Push(KIND_LOG, partial_prio, partial, false);
        partial_len = 0;
    }
}

void latte_console_log(int prio, const char *fmt, va_list ap, int endline)
{
    char s[LINE];
    vsnprintf(s, sizeof(s), fmt, ap);
    SDL_LockSpinlock(&partial_lock);
    partial_prio = prio;
    for (const char *p = s; *p; p++)
    {
        if (*p == '\n')
        {
            FlushPartial();
        }
        else if (partial_len < LINE - 1)
        {
            partial[partial_len++] = *p;
        }
    }
    if (endline)
    {
        FlushPartial();
    }
    SDL_UnlockSpinlock(&partial_lock);
}

void latte_console_putc(int prio, int c)
{
    SDL_LockSpinlock(&partial_lock);
    partial_prio = prio;
    if (c == '\n')
    {
        FlushPartial();
    }
    else if (partial_len < LINE - 1)
    {
        partial[partial_len++] = (char)c;
    }
    SDL_UnlockSpinlock(&partial_lock);
}

int latte_console_lines(int after, int *meta, char *text, int max)
{
    int n = 0;
    SDL_LockSpinlock(&ring_lock);
    int from = after + 1;
    if (from < ring_serial - RING + 1)
    {
        from = ring_serial - RING + 1;
    }
    if (from < 1)
    {
        from = 1;
    }
    for (int s = from; s <= ring_serial && n < max; s++, n++)
    {
        const console_line_t *l = &ring[s % RING];
        meta[n * 4] = l->serial;
        meta[n * 4 + 1] = l->kind;
        meta[n * 4 + 2] = l->sub;
        meta[n * 4 + 3] = l->replaces;
        memcpy(text + (size_t)n * LINE, l->text, LINE);
    }
    SDL_UnlockSpinlock(&ring_lock);
    return n;
}

static default_t *FindDefault(const char *name)
{
    // not M_LookupDefault: a miss there logs "Unknown config key"
    for (default_t *dp = defaults; dp && dp->name; dp++)
    {
        if (dp->type != menu && !strcasecmp(dp->name, name))
        {
            return dp;
        }
    }
    return NULL;
}

static setup_menu_t *ItemOf(default_t *dp)
{
    setup_menu_t *item = dp->setup_menu;
    return item && (item->m_flags & S_HASDEFPTR) && item->var.def == dp ? item : NULL;
}

static boolean LatteKeeps(const char *name)
{
    static const char *const kept[] = {"uncapped", "fullscreen", "use_vsync", "fpslimit", "correct_aspect_ratio",
                                       "max_video_width", "max_video_height", "grabmouse", "realtic_clock_rate",
                                       "smooth_scaling", "vga_porch_flash", "disk_icon", "video_display", NULL};
    for (int i = 0; kept[i]; i++)
    {
        if (!strcasecmp(name, kept[i]) || !strncasecmp(name, "window_", 7))
        {
            return true;
        }
    }
    return false;
}

// as mn_setup.c NextItemAvailable: array_size works only on a run-time m_array
static int NameCount(default_t *dp, const char **strings)
{
    if (!strings)
    {
        return 0;
    }
    return dp->limit.max == UL ? array_size(strings) : dp->limit.max + 1;
}

static void ValueText(default_t *dp, int v, char *out, int cap)
{
    setup_menu_t *item = ItemOf(dp);
    if (item && item->m_flags & S_ONOFF)
    {
        snprintf(out, cap, "%s", v ? "on" : "off");
        return;
    }
    if (item && item->m_flags & (S_CHOICE | S_THERMO))
    {
        const char **strings = latte_setup_strings(item->strings_id);
        if (strings && v >= 0 && v < NameCount(dp, strings) && strings[v])
        {
            snprintf(out, cap, "%s", strings[v]);
            return;
        }
    }
    snprintf(out, cap, "%d", v);
}

static void PrintSetting(default_t *dp)
{
    char now[64], def[64];
    if (dp->help && *dp->help)
    {
        Answer(ANSWER_OK, "%s.", dp->help);
    }
    if (dp->type == string)
    {
        Answer(ANSWER_OK, "It is currently \"%s\" and is \"%s\" by default.", *dp->location.s ? *dp->location.s : "",
               dp->defaultvalue.string ? dp->defaultvalue.string : "");
        return;
    }
    if (dp->type == input)
    {
        Answer(ANSWER_OK, "A key binding: Woof's Key Bindings page sets it.");
        return;
    }
    ValueText(dp, *dp->location.i, now, sizeof(now));
    ValueText(dp, dp->defaultvalue.number, def, sizeof(def));
    Answer(ANSWER_OK, "It is currently %s and is %s by default.", now, def);
    if (dp->current.i && *dp->current.i != *dp->location.i)
    {
        ValueText(dp, *dp->current.i, now, sizeof(now));
        Answer(ANSWER_OK, "The game still has %s until the next one.", now);
    }
}

static boolean ParseValue(default_t *dp, setup_menu_t *item, const char *text, int *out)
{
    if (item->m_flags & S_ONOFF)
    {
        if (!strcasecmp(text, "on") || !strcasecmp(text, "1") || !strcasecmp(text, "true") || !strcasecmp(text, "yes"))
        {
            *out = 1;
            return true;
        }
        if (!strcasecmp(text, "off") || !strcasecmp(text, "0") || !strcasecmp(text, "false") || !strcasecmp(text, "no"))
        {
            *out = 0;
            return true;
        }
        return false;
    }
    char *end;
    const long v = strtol(text, &end, 10);
    if (end != text && !*end)
    {
        *out = (int)v;
        return true;
    }
    if (item->m_flags & (S_CHOICE | S_THERMO))
    {
        const char **strings = latte_setup_strings(item->strings_id);
        const int n = NameCount(dp, strings), now = *dp->location.i;
        // names repeat at a vanilla complevel (weapon slots): the current one wins
        if (strings && now >= 0 && now < n && strings[now] && !strcasecmp(strings[now], text))
        {
            *out = now;
            return true;
        }
        for (int i = 0; strings && i < n; i++)
        {
            if (strings[i] && !strcasecmp(strings[i], text))
            {
                *out = i;
                return true;
            }
        }
    }
    return false;
}

static void SetSetting(default_t *dp, const char *text)
{
    setup_menu_t *item = ItemOf(dp);
    if (dp->type == input)
    {
        Answer(ANSWER_REFUSED, "%s is a key binding: Woof's Key Bindings page sets it.", dp->name);
        return;
    }
    if (dp->type == string || !item)
    {
        Answer(ANSWER_REFUSED, "%s is not on Woof's setup pages: the console only reads it.", dp->name);
        return;
    }
    if (LatteKeeps(dp->name))
    {
        Answer(ANSWER_REFUSED, "%s is Latte's own to keep.", dp->name);
        return;
    }
    if (dp->modified)
    {
        Answer(ANSWER_REFUSED, "%s is set by the WAD's OPTIONS lump.", dp->name);
        return;
    }
    if (latte_setup_disabled(item->m_flags))
    {
        Answer(ANSWER_REFUSED, "%s cannot change now (its item is off in Woof's menu).", dp->name);
        return;
    }
    int value;
    if (!ParseValue(dp, item, text, &value))
    {
        Answer(ANSWER_BADVALUE, "%s isn't a value %s takes.", text, dp->name);
        return;
    }
    int min = dp->limit.min, max = dp->limit.max;
    if (max == UL && item->m_flags & (S_CHOICE | S_THERMO))
    {
        const char **strings = latte_setup_strings(item->strings_id);
        if (strings)
        {
            max = array_size(strings) - 1;
        }
    }
    const int saved_warning = warning_about_changes, saved_print = print_warning_about_changes;
    warning_about_changes = print_warning_about_changes = 0;
    boolean clamped = false;
    if ((min != UL && value < min) || (max != UL && value > max))
    {
        clamped = true;
        value = CLAMP(value, min, max);
    }
    *dp->location.i = value;
    const int flags = item->m_flags;
    if (flags & (S_LEVWARN | S_PRGWARN))
    {
        warning_about_changes = flags;
    }
    else if (dp->current.i)
    {
        *dp->current.i = value;
    }
    if (item->action)
    {
        item->action();
    }
    const int warned = warning_about_changes;
    warning_about_changes = saved_warning;
    print_warning_about_changes = saved_print;
    char shown[64];
    ValueText(dp, value, shown, sizeof(shown));
    if (warned & S_LEVWARN)
    {
        Answer(ANSWER_NEXTGAME, "%s is now %s, from the next game on.", dp->name, shown);
    }
    else if (warned & S_PRGWARN)
    {
        Answer(ANSWER_RESTART, "%s is now %s, once Woof is started again.", dp->name, shown);
    }
    else if (clamped)
    {
        Answer(ANSWER_BADVALUE, "Value out of range: %s is now %s.", dp->name, shown);
    }
    else
    {
        Answer(ANSWER_OK, "%s is now %s.", dp->name, shown);
    }
}

static int CheatParams(const cheat_sequence_t *c, const char *word)
{
    const size_t len = strlen(c->sequence);
    const int np = c->arg < 0 ? -c->arg : 0;
    return strlen(word) == len + np && !strncmp(word, c->sequence, len) ? np : -1;
}

static cheat_sequence_t *FindCheat(const char *word, char *params)
{
    if (gamestate != GS_LEVEL || (strictmode && demorecording))
    {
        return NULL;
    }
    for (cheat_sequence_t *c = cheats_table; c->sequence; c++)
    {
        const int np = CheatParams(c, word);
        if (np < 0 || !latte_cheat_allowed(c->when) || (c->when & not_deh && c->deh_modified))
        {
            continue;
        }
        memset(params, 0, MAX_CHEAT_PARAMS + 1);
        memcpy(params, word + strlen(c->sequence), np);
        return c;
    }
    return NULL;
}

static boolean CheatWord(const char *word)
{
    for (cheat_sequence_t *c = cheats_table; c->sequence; c++)
    {
        if (!(c->when & beta_only) && CheatParams(c, word) >= 0)
        {
            return true;
        }
    }
    return false;
}

static void RunCheat(cheat_sequence_t *c, char *params)
{
    if (c->arg < 0)
    {
        c->func.s(params);
    }
    else
    {
        c->func.i(c->arg);
    }
}

typedef struct
{
    char word[LINE];
    char rest[LINE];
    char joined[LINE];
} parsed_t;

static void Parse(const char *line, parsed_t *p)
{
    while (*line == ' ')
    {
        line++;
    }
    int i = 0;
    for (; line[i] && line[i] != ' ' && i < LINE - 1; i++)
    {
        p->word[i] = (char)tolower((unsigned char)line[i]);
    }
    p->word[i] = '\0';
    const char *r = line + i;
    while (*r == ' ')
    {
        r++;
    }
    snprintf(p->rest, LINE, "%s", r);
    for (int e = (int)strlen(p->rest) - 1; e >= 0 && p->rest[e] == ' '; e--)
    {
        p->rest[e] = '\0';
    }
    int j = 0;
    for (const char *s = line; *s && j < LINE - 1; s++)
    {
        if (*s != ' ')
        {
            p->joined[j++] = (char)tolower((unsigned char)*s);
        }
    }
    p->joined[j] = '\0';
}

static void LowerCopy(char *dst, const char *src)
{
    snprintf(dst, LINE, "%s", src);
    for (; *dst; dst++)
    {
        *dst = (char)tolower((unsigned char)*dst);
    }
}

static void ListSettings(const char *filter)
{
    char low[LINE];
    LowerCopy(low, filter);
    char head[LINE];
    snprintf(head, sizeof(head), *low ? "WOOF SETTINGS: %s" : "WOOF SETTINGS", filter);
    Push(KIND_ANSWER, ANSWER_HEADER, head, false);
    int shown = 0;
    for (default_t *dp = defaults; dp && dp->name; dp++)
    {
        if (dp->type == menu)
        {
            continue;
        }
        char name[LINE], help[LINE], helplow[LINE];
        LowerCopy(name, dp->name);
        snprintf(help, sizeof(help), "%s", dp->help ? dp->help : "");
        LowerCopy(helplow, help);
        if (*low && !strstr(name, low) && !strstr(helplow, low))
        {
            continue;
        }
        char value[64];
        if (dp->type == string)
        {
            snprintf(value, sizeof(value), "\"%s\"", *dp->location.s ? *dp->location.s : "");
        }
        else if (dp->type == input)
        {
            snprintf(value, sizeof(value), "key binding");
        }
        else
        {
            ValueText(dp, *dp->location.i, value, sizeof(value));
        }
        char row[LINE];
        snprintf(row, sizeof(row), "%s\t%s%s(%s)", dp->name, help, *help ? " " : "", value);
        Push(KIND_ANSWER, ANSWER_ROW, row, false);
        shown++;
    }
    if (!shown)
    {
        Answer(ANSWER_REFUSED, "No setting holds \"%s\".", filter);
    }
}

static boolean MapCheat(const char *arg, char *out)
{
    int e, m;
    if ((sscanf(arg, "%*1[mM]%*1[aA]%*1[pP]%2d", &m) == 1 || sscanf(arg, "%2d", &m) == 1) && m >= 0 && m <= 99)
    {
        snprintf(out, 16, "idclev%02d", m);
        return true;
    }
    if (sscanf(arg, "%*1[eE]%1d%*1[mM]%1d", &e, &m) == 2)
    {
        snprintf(out, 16, "idclev%d%d", e, m);
        return true;
    }
    return false;
}

static void Execute(const char *line)
{
    parsed_t p;
    Parse(line, &p);
    default_t *dp = FindDefault(p.word);
    if (dp)
    {
        if (*p.rest)
        {
            SetSetting(dp, p.rest);
        }
        else
        {
            PrintSetting(dp);
        }
        return;
    }
    char params[MAX_CHEAT_PARAMS + 1];
    cheat_sequence_t *c = FindCheat(p.joined, params);
    if (c)
    {
        RunCheat(c, params);
        return;
    }
    if (!strcmp(p.word, "map"))
    {
        char warp[16];
        if (!MapCheat(p.rest, warp) || !(c = FindCheat(warp, params)))
        {
            Answer(ANSWER_REFUSED, "map takes MAPxx or ExMy, in a level.");
            return;
        }
        RunCheat(c, params);
    }
    else if (netgame && (!strcmp(p.word, "nextlevel") || !strcmp(p.word, "prevlevel") || !strcmp(p.word, "restart")))
    {
        Answer(ANSWER_REFUSED, "%s can't be used in co-op.", p.word);
    }
    else if (!strcmp(p.word, "nextlevel") || !strcmp(p.word, "prevlevel"))
    {
        if (gamestate != GS_LEVEL || !(p.word[0] == 'n' ? G_GotoNextLevel(NULL, NULL) : G_GotoPrevLevel()))
        {
            Answer(ANSWER_REFUSED, "There is no %s level to go to.", p.word[0] == 'n' ? "next" : "previous");
        }
    }
    else if (!strcmp(p.word, "restart"))
    {
        if ((gamestate == GS_LEVEL || gamestate == GS_INTERMISSION) && !menuactive)
        {
            sendreload = true;
        }
        else
        {
            Answer(ANSWER_REFUSED, "restart works in a level.");
        }
    }
    else if (!strcmp(p.word, "quit"))
    {
        latte_menu_quit();
    }
    else if (!strcmp(p.word, "settings"))
    {
        ListSettings(p.rest);
    }
    else if (CheatWord(p.joined))
    {
        Answer(ANSWER_REFUSED, "%s can't be used now.", p.joined);
    }
    else
    {
        char typed[LINE] = "";
        sscanf(line, " %255s", typed);
        Answer(ANSWER_REFUSED, "%s isn't a valid command.", typed);
    }
}

boolean latte_console_down;
static int console_away;

static boolean Moves(gameaction_t a)
{
    return a != ga_nothing && a != ga_savegame && a != ga_screenshot && a != ga_saveautosave;
}

int latte_console_away(void)
{
    return console_away;
}

static char queue[QUEUE][LINE];
static int queue_head, queue_tail;
static SDL_SpinLock queue_lock;

int latte_console_submit(const char *line)
{
    int rc = 0;
    SDL_LockSpinlock(&queue_lock);
    if ((queue_tail + 1) % QUEUE == queue_head)
    {
        rc = -1;
    }
    else
    {
        snprintf(queue[queue_tail], LINE, "%s", line);
        queue_tail = (queue_tail + 1) % QUEUE;
    }
    SDL_UnlockSpinlock(&queue_lock);
    return rc;
}

static char toggle_msg[LINE];
static SDL_SpinLock toggle_lock;

void latte_toggle_message(const char *text)
{
    SDL_LockSpinlock(&toggle_lock);
    snprintf(toggle_msg, sizeof(toggle_msg), "%s", text);
    SDL_UnlockSpinlock(&toggle_lock);
}

void latte_console_drain(void)
{
    static int entered_epoch = -1;
    char toggle[LINE];
    SDL_LockSpinlock(&toggle_lock);
    memcpy(toggle, toggle_msg, LINE);
    toggle_msg[0] = '\0';
    SDL_UnlockSpinlock(&toggle_lock);
    if (*toggle)
    {
        togglemsg("%s", toggle);
    }
    if (gamestate == GS_LEVEL && latte_level_epoch != entered_epoch)
    {
        entered_epoch = latte_level_epoch;
        const char *title = G_GetLevelTitle();
        if (title && *title)
        {
            char s[LINE];
            snprintf(s, sizeof(s), "You entered %s.", title);
            Push(KIND_LEVEL, 0, s, false);
        }
    }
    for (;;)
    {
        char line[LINE];
        SDL_LockSpinlock(&queue_lock);
        const boolean any = queue_head != queue_tail;
        if (any)
        {
            memcpy(line, queue[queue_head], LINE);
            queue_head = (queue_head + 1) % QUEUE;
        }
        SDL_UnlockSpinlock(&queue_lock);
        if (!any)
        {
            break;
        }
        const gameaction_t action = gameaction;
        const boolean reload = sendreload, menu = menuactive;
        Execute(line);
        if ((gameaction != action && Moves(gameaction)) || (sendreload && !reload) || (menuactive && !menu))
        {
            // G_Ticker skips the restart ticcmd while paused
            latte_console_down = false;
            console_away++;
        }
    }
}

int latte_console_names(char *buf, int cap)
{
    int need = 0;
#define ADD(k, s)                                                                                                    \
    do                                                                                                               \
    {                                                                                                                \
        const int len_ = (int)strlen(s);                                                                             \
        if (need + len_ + 2 <= cap)                                                                                  \
        {                                                                                                            \
            buf[need] = (k);                                                                                         \
            memcpy(buf + need + 1, (s), (size_t)len_ + 1);                                                          \
        }                                                                                                            \
        need += len_ + 2;                                                                                            \
    } while (0)
    for (default_t *dp = defaults; dp && dp->name; dp++)
    {
        if (dp->type != menu)
        {
            ADD('s', dp->name);
        }
    }
    for (cheat_sequence_t *c = cheats_table; c->sequence; c++)
    {
        if (!(c->when & beta_only))
        {
            ADD('c', c->sequence);
        }
    }
    static const char *const words[] = {"map", "nextlevel", "prevlevel", "restart", "quit", "settings", NULL};
    for (int i = 0; words[i]; i++)
    {
        ADD('w', words[i]);
    }
#undef ADD
    return need;
}

void latte_console_set_down(int down)
{
    latte_console_down = down != 0;
}

void latte_menu_sound(int open)
{
    const int id = open ? sfx_swtchn : sfx_swtchx;
    if (!(S_sfx[id].flags & SFX_Random))
    {
        S_StartSoundPitch(NULL, id, PITCH_NONE);
    }
}
