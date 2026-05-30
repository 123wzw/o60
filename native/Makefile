# Makefile for Heap Diagnostic Agent Native Library

OS := $(shell uname -s 2>/dev/null || echo Windows)
ARCH := $(shell uname -m 2>/dev/null || echo x86_64)

JAVA_HOME ?= $(shell dirname $$(dirname $$(readlink -f $$(which java))))

ifeq ($(OS), Linux)
    LIB_NAME = libheapagent.so
    JAVA_INCLUDES = -I$(JAVA_HOME)/include -I$(JAVA_HOME)/include/linux
    LDFLAGS = -shared -fPIC
    CXXFLAGS = -fPIC -O2 -Wall -Wextra -std=c++11
else ifeq ($(OS), Darwin)
    LIB_NAME = libheapagent.dylib
    JAVA_INCLUDES = -I$(JAVA_HOME)/include -I$(JAVA_HOME)/include/darwin
    LDFLAGS = -dynamiclib -fPIC
    CXXFLAGS = -fPIC -O2 -Wall -Wextra -std=c++11
else
    LIB_NAME = heapagent.dll
    JAVA_INCLUDES = -I"$(JAVA_HOME)/include" -I"$(JAVA_HOME)/include/win32"
    LDFLAGS = -shared -Wl,--add-stdcall-alias
    CXXFLAGS = -O2 -Wall -Wextra -std=c++11
endif

TARGET_DIR = ../target/native
SRC = heap_agent.cpp
OBJ = $(TARGET_DIR)/heap_agent.o
TARGET = $(TARGET_DIR)/$(LIB_NAME)

.PHONY: all clean prepare

all: prepare $(TARGET)

prepare:
	@mkdir -p $(TARGET_DIR)

$(TARGET): $(OBJ)
	$(CXX) $(LDFLAGS) -o $@ $^

$(OBJ): $(SRC)
	$(CXX) $(CXXFLAGS) $(JAVA_INCLUDES) -c $< -o $@

clean:
	rm -rf $(TARGET_DIR)

install: $(TARGET)
	@echo "Native library built at: $(TARGET)"
