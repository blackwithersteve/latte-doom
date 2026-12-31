//
//  Copyright (C) 2022-2025 Fabian Greffrath
//  Copyright (C) 2026 blackwithersteve
//
//  This program is free software; you can redistribute it and/or
//  modify it under the terms of the GNU General Public License
//  as published by the Free Software Foundation; either version 2
//  of the License, or (at your option) any later version.
//
//  This program is distributed in the hope that it will be useful,
//  but WITHOUT ANY WARRANTY; without even the implied warranty of
//  MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
//  GNU General Public License for more details.
//

#include <setjmp.h>
#include <stdlib.h>

#include "i_exit.h"
#include "i_printf.h"

typedef struct atexit_listentry_s
{
    atexit_func_t func;
    boolean run_on_error;
    struct atexit_listentry_s *next;
    const char *name;
} atexit_listentry_t;

static atexit_listentry_t *exit_funcs[exit_priority_max];
static exit_priority_t exit_priority;

jmp_buf latte_exit_jmp;
int latte_exit_armed;
int latte_exit_code;

void I_AtExitPrio(atexit_func_t func, boolean run_on_error, const char *name,
                  exit_priority_t priority)
{
    atexit_listentry_t *entry = malloc(sizeof(*entry));
    entry->func = func;
    entry->run_on_error = run_on_error;
    entry->next = exit_funcs[priority];
    entry->name = name;
    exit_funcs[priority] = entry;
}

void I_SafeExit(int rc)
{
    atexit_listentry_t *entry;

    if (rc == 0)
    {
        extern void latte_coop_farewell(void);
        latte_coop_farewell();
    }
    for (; exit_priority < exit_priority_max; ++exit_priority)
    {
        while ((entry = exit_funcs[exit_priority]))
        {
            exit_funcs[exit_priority] = exit_funcs[exit_priority]->next;
            if (rc == 0 || entry->run_on_error)
            {
                I_Printf(VB_DEBUG, "Exit Sequence[%d]: %s (%d)", exit_priority,
                         entry->name, rc);
                entry->func();
            }
        }
    }

    latte_exit_code = rc;
    if (latte_exit_armed)
    {
        latte_exit_armed = 0;
        longjmp(latte_exit_jmp, 1);
    }
    exit(rc);
}

void I_AtSignal(atexit_func_t func)
{
    (void)func;
}
