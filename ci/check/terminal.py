"""Runs a command in a terminal and answers its questions: terminal.py <file with an answer in each line> <command>...
Prints all that somebody would see on the screen."""

import os
import pty
import sys
import time

with open(sys.argv[1], encoding="utf-8") as file:
    answers = file.read().splitlines()


def read(terminal):
    shown = os.read(terminal, 1024)
    if shown.endswith(b": ") and answers:
        time.sleep(0.3)
        os.write(terminal, answers.pop(0).encode() + b"\n")
    return shown


sys.exit(os.waitstatus_to_exitcode(pty.spawn(sys.argv[2:], read)))
