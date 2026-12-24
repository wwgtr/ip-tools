package com.wwgtr.iptools;

interface IShell {
    void destroy() = 16777114; // transaction id reserved by Shizuku
    String run(in String[] command) = 1;
}
