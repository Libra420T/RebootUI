package com.libra420t.rebootui;

interface ISystemUiService {
    void destroy() = 16777114;
    int restartSystemUi() = 1;
    String applyKeepAliveFix() = 2;
}