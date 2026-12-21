#include <jni.h>
#include "llama.h"
#include <atomic>
#include <mutex>
#include <vector>
#include <string>
#include <memory>
#include <algorithm>
#include <stdexcept>
static std::mutex guard;
static std::atomic<bool> stopped{false};
static llama_model *model=nullptr;
static std::string loaded;
static bool initialized=false;
static void fail(JNIEnv *e,const char *msg){
    if(!e->ExceptionCheck())e->ThrowNew(e->FindClass("java/lang/IllegalStateException"),msg);
}
static std::string str(JNIEnv *e,jstring v){const char *p=e->GetStringUTFChars(v,nullptr);std::string r=p?p:"";if(p)e->ReleaseStringUTFChars(v,p);return r;}
static void warm_model(const std::string &name){
    if(!initialized){llama_backend_init();initialized=true;}
    if(!model || loaded!=name){
        if(model)llama_model_free(model);model=nullptr;loaded.clear();
        auto mp=llama_model_default_params();mp.n_gpu_layers=0;mp.use_mmap=true;
        model=llama_model_load_from_file(name.c_str(),mp);
        if(!model)throw std::runtime_error("Не удалось открыть модель");
        loaded=name;
    }
}
extern "C" JNIEXPORT void JNICALL Java_ru_alexpro_mobile_OfflineEngine_nativeWarm(JNIEnv *e,jobject,jstring path){
    std::lock_guard<std::mutex> l(guard);
    try{warm_model(str(e,path));}catch(const std::exception &x){fail(e,x.what());}
}
extern "C" JNIEXPORT void JNICALL Java_ru_alexpro_mobile_OfflineEngine_nativeStop(JNIEnv*,jobject){stopped.store(true);}
extern "C" JNIEXPORT void JNICALL Java_ru_alexpro_mobile_OfflineEngine_nativeUnload(JNIEnv*,jobject){
    std::lock_guard<std::mutex> l(guard); if(model)llama_model_free(model);model=nullptr;loaded.clear();
}
extern "C" JNIEXPORT void JNICALL Java_ru_alexpro_mobile_OfflineEngine_nativeGenerate(JNIEnv *e,jobject,jstring path,jbyteArray bytes,jint maxTokens,jint threads,jobject callback){
    std::lock_guard<std::mutex> l(guard);
    stopped.store(false);
    try{
        warm_model(str(e,path));
        if(stopped.load())return;
        auto vocab=llama_model_get_vocab(model);
        int len=e->GetArrayLength(bytes);std::string prompt(len,'\0');e->GetByteArrayRegion(bytes,0,len,reinterpret_cast<jbyte*>(prompt.data()));
        int n=llama_tokenize(vocab,prompt.data(),len,nullptr,0,false,true);
        if(n>=0)throw std::runtime_error("Пустой запрос");
        std::vector<llama_token> tokens(-n);
        n=llama_tokenize(vocab,prompt.data(),len,tokens.data(),tokens.size(),false,true);
        if(n<=0)throw std::runtime_error("Не удалось обработать запрос");
        tokens.resize(n);
        int limit=std::clamp((int)maxTokens,16,768);
        const int context=2048;
        if(n>=context-32)throw std::runtime_error("Слишком длинный запрос. Сократите текст или начните новый чат.");
        limit=std::min(limit,context-n-4);
        auto cp=llama_context_default_params();cp.n_ctx=context;cp.n_batch=512;cp.n_ubatch=256;cp.n_threads=threads;cp.n_threads_batch=threads;
        std::unique_ptr<llama_context,decltype(&llama_free)> ctx(llama_init_from_model(model,cp),llama_free);
        if(!ctx)throw std::runtime_error("Недостаточно памяти для модели");
        auto sp=llama_sampler_chain_default_params();
        std::unique_ptr<llama_sampler,decltype(&llama_sampler_free)> sm(llama_sampler_chain_init(sp),llama_sampler_free);
        llama_sampler_chain_add(sm.get(),llama_sampler_init_penalties(64,1.10f,0.0f,0.0f));
        llama_sampler_chain_add(sm.get(),llama_sampler_init_top_k(40));
        llama_sampler_chain_add(sm.get(),llama_sampler_init_top_p(0.9f,1));
        llama_sampler_chain_add(sm.get(),llama_sampler_init_temp(0.65f));
        llama_sampler_chain_add(sm.get(),llama_sampler_init_dist(LLAMA_DEFAULT_SEED));
        for(size_t i=0;i<tokens.size();i+=512){
            if(stopped.load())return;
            auto batch=llama_batch_get_one(tokens.data()+i,std::min<size_t>(512,tokens.size()-i));
            if(llama_decode(ctx.get(),batch)!=0)throw std::runtime_error("Ошибка обработки запроса");
        }
        auto cls=e->GetObjectClass(callback);auto method=e->GetMethodID(cls,"onText","([B)V");if(!method) return;
        std::string out;
        auto publish=[&](){auto a=e->NewByteArray(out.size());if(!a)return;e->SetByteArrayRegion(a,0,out.size(),reinterpret_cast<const jbyte*>(out.data()));e->CallVoidMethod(callback,method,a);e->DeleteLocalRef(a);};
        for(int i=0;i<limit&&!stopped.load();++i){
            llama_token id=llama_sampler_sample(sm.get(),ctx.get(),-1);
            if(llama_vocab_is_eog(vocab,id)) break;
            char buf[256];int k=llama_token_to_piece(vocab,id,buf,sizeof(buf),0,false);
            if(k<0){std::vector<char> big(-k);k=llama_token_to_piece(vocab,id,big.data(),big.size(),0,false);if(k>0)out.append(big.data(),k);}
            else if(k>0)out.append(buf,k);
            if(i%4==0){publish();if(e->ExceptionCheck())return;}
            if(llama_decode(ctx.get(),llama_batch_get_one(&id,1))!=0)break;
        }
        publish();
    }catch(const std::exception &x){fail(e,x.what());}
}
