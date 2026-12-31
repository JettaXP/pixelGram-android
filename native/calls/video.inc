JNI_OBJECT_FUNC(void, voip_TgCallsController, setReceiver, jlong ptr, jobject sink) {
  auto context = jni::jlong_to_ptr<TgCallsContext *>(ptr);
  context->receiver = webrtc::JavaToNativeVideoSink(env, sink);
  context->tgcalls->setIncomingVideoOutput(context->receiver);
}

JNI_OBJECT_FUNC(void, voip_TgCallsController, setCapture, jlong ptr, jobject source, jboolean screen) {
  auto context = jni::jlong_to_ptr<TgCallsContext *>(ptr);
  if (context->capture) {
    context->capture->setState(tgcalls::VideoState::Inactive);
    context->tgcalls->setVideoCapture(nullptr);
    context->capture.reset();
  }
  if (!source) return;
  auto platform = std::make_shared<tgcalls::AndroidContext>(env);
  auto bind = env->GetMethodID(platform->getJavaCapturerClass(), "bind", "(Lcom/pixelgram/android/calls/VideoSource;)V");
  env->CallVoidMethod(platform->getJavaCapturer(), bind, source);
  if (env->ExceptionCheck()) return;
  context->capture = tgcalls::VideoCaptureInterface::Create(tgcalls::StaticThreads::getThreads(), "front", screen, platform);
  context->tgcalls->setVideoCapture(context->capture);
  context->capture->setState(tgcalls::VideoState::Active);
}
