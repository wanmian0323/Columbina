#pragma once
#include <cstdint>
#include <cstddef>

// Allow existing standard ARM64 inline hooks at known function entries only.
// The caller MUST first check the exact game's ELF build ID. Interior ABI guards
// remain byte-exact. No package/module names are inspected and no hook is removed.
namespace HookCompatibility {
inline constexpr uintptr_t sites[] = {
    0x7e8cb08, 0xabac65c, 0xc805610, 0x7d7dae0,
    0xe635ac4, 0xe3b57fc, 0x9d1ab20, 0x9d1acc8, 0x9d1a1b0,
    0xe1d4974, 0xc538430, 0xa090d1c, 0xabcc9c0, 0xabcce70,
    0xabcd5bc, 0xd39bc18, 0xd38abd8, 0x82cdc50, 0xabbf444,
    0xabbf924, 0x5d12040, 0xd9c7e8c, 0xc23af30,
    // Read/write functions also called by the keyboard/visual adapters.
    0xd3b1274, 0xd3944a4, 0xe1cb1fc, 0xd3cbaa4, 0xd3cb740, 0xd104b18,
    0x8dc5ed0, 0x8dc5ed4, 0x8dc5ed8, 0x8dc5edc,
    0xc806d20, 0xc8055f4, 0x8f40a8c, 0x8f40a98, 0x9f19f10,
    0xabce594, 0xc53842c,
};
struct Branch { uintptr_t target=0; size_t bytes=0; };
inline int64_t signedBits(uint64_t value,unsigned bits) {
    const uint64_t sign=uint64_t(1)<<(bits-1);
    return int64_t(value^sign)-int64_t(sign);
}
template<class Memory> Branch branch(Memory& memory,uintptr_t at) {
    uint32_t first=0;
    if((at&3)||!memory.read(at,&first,sizeof first))return {};
    uintptr_t target=0;size_t bytes=0;
    if((first&0xfc000000)==0x14000000) {
        // B imm26 (not BL): the near-branch trampoline occupies only 4 bytes.
        target=uintptr_t(int64_t(at)+signedBits(first&0x03ffffff,26)*4);bytes=4;
    } else if(first==0x58000050||first==0x58000051) {
        // LDR X16/X17, #8; BR X16/X17; aligned 64-bit destination.
        uint32_t second=0;const uint32_t reg=first&31;
        if(!memory.read(at+4,&second,4)||second!=(0xd61f0000|(reg<<5))||
           !memory.read(at+8,&target,8))return {};
        bytes=16;
    } else if((first&0x9f00001f)==0x90000010||(first&0x9f00001f)==0x90000011) {
        // ADRP X16/X17; ADD Xn,Xn,#imm12; BR Xn (Dobby's 12-byte form).
        uint32_t add=0,jump=0;const uint32_t reg=first&31;
        if(!memory.read(at+4,&add,4)||!memory.read(at+8,&jump,4)||
           (add&0xffc003ff)!=(0x91000000|(reg<<5)|reg)||
           jump!=(0xd61f0000|(reg<<5)))return {};
        uint64_t immediate=((uint64_t(first>>5)&0x7ffff)<<2)|((first>>29)&3);
        target=uintptr_t(int64_t(at&~uintptr_t(4095))+signedBits(immediate,21)*4096+
                         ((add>>10)&0xfff));bytes=12;
    }
    if(!bytes||target<65536||target>=(uintptr_t(1)<<48)||(target&3)||
       (target>=at&&target<at+bytes)||!memory.executable(target,4))return {};
    return {target,bytes};
}
template<class Memory> size_t compatibleBranch(Memory& memory,uintptr_t at) {
    Branch first=branch(memory,at);if(!first.bytes)return 0;
    uintptr_t visited[8]{at};size_t count=1;uintptr_t next=first.target;
    for(;;){
        for(size_t i=0;i<count;i++)if(visited[i]==next)return 0;
        if(count==8)return 0;
        visited[count++]=next;
        uint32_t instruction=0;
        if(!memory.read(next,&instruction,4))return 0;
        Branch b=branch(memory,next);
        if(!b.bytes){
            // Do not mistake an invalid/cyclic trampoline for a final function.
            if((instruction&0xfc000000)==0x14000000||
               instruction==0x58000050||instruction==0x58000051||
               (instruction&0x9f00001f)==0x90000010||
               (instruction&0x9f00001f)==0x90000011||instruction==0)return 0;
            return first.bytes;
        }
        next=b.target;
    }
}
template<class Memory> bool matches(Memory& memory,uintptr_t base,uintptr_t rva,uint32_t expected,
                                    bool* chained=nullptr) {
    uint32_t actual=0;
    if(!memory.read(base+rva,&actual,4))return false;
    if(actual==expected)return true;
    for(uintptr_t start:sites){
        if(rva<start||rva-start>=16)continue;
        size_t bytes=compatibleBranch(memory,base+start);
        if(bytes&&rva-start<bytes){if(chained)*chained=true;return true;}
    }
    return false;
}
}
