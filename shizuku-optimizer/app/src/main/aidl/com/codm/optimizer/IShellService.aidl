package com.codm.optimizer;
interface IShellService {
    String getSize() = 0;
    String setSize(int width, int height) = 1;
    String resetSize() = 2;
    void destroy() = 16777114;
}
