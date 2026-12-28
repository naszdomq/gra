package pl.maciek.sluchacz;
final class Hook { static void init() { Resolver.base = Resolver.webcast = "http://10.0.2.2:8099"; State.minute = 2000; LiveAudio.step = 300; } }
