#include <torch/torch.h>

#include <memory>
#include <mutex>
#include <optional>
#include <span>
#include <string>
#include <string_view>
#include <unordered_map>
#include <vector>

namespace dev_kilan_torch {

struct Failed { std::string message; };

struct Linear { torch::nn::Linear layer; };

template <class T> class Table {
    std::mutex lock;
    std::unordered_map<int64_t, std::shared_ptr<T>> objects;
public:
    int64_t keep(T object, int64_t handle) { std::lock_guard guard(lock); objects.emplace(handle, std::make_shared<T>(std::move(object))); return handle; }
    std::shared_ptr<T> get(int64_t handle) {
        std::lock_guard guard(lock);
        auto found = objects.find(handle);
        if (found == objects.end()) throw std::runtime_error("this handle is closed");
        return found->second;
    }
    void remove(int64_t handle) { std::lock_guard guard(lock); objects.erase(handle); }
};

static std::atomic<int64_t> next = 1;
static Table<torch::Tensor> tensors;
static Table<Linear> models;

template <class F> auto translate(F action) { try { return action(); } catch (const c10::Error &e) { throw Failed {e.what_without_backtrace()}; } }

std::string version() { return TORCH_VERSION; }
int64_t zeros(int64_t rows, int64_t columns) { return translate([&] { return tensors.keep(torch::zeros({rows, columns}), next++); }); }
int64_t random(int64_t rows, int64_t columns, int64_t seed) { return translate([&] { torch::manual_seed(seed); return tensors.keep(torch::rand({rows, columns}), next++); }); }
void set(int64_t tensor, int64_t index, double value) { tensors.get(tensor)->view(-1)[index] = value; }
double value_at(int64_t tensor, int64_t index) { return tensors.get(tensor)->view(-1)[index].item<double>(); }
int64_t size(int64_t tensor) { return tensors.get(tensor)->numel(); }
int64_t product(int64_t first, int64_t second) { return translate([&] { return tensors.keep(torch::matmul(*tensors.get(first), *tensors.get(second)), next++); }); }
int64_t linear(int64_t inputs, int64_t outputs) { return translate([&] { torch::manual_seed(1); return models.keep(Linear {torch::nn::Linear(inputs, outputs)}, next++); }); }
double learn(int64_t model, int64_t input, int64_t wanted, double rate) {
    return translate([&] {
        auto layer = models.get(model)->layer;
        layer->zero_grad();
        auto loss = torch::mse_loss(layer->forward(*tensors.get(input)), *tensors.get(wanted));
        loss.backward();
        torch::NoGradGuard guard;
        for (auto &parameter : layer->parameters()) parameter -= rate * parameter.grad();
        return loss.item<double>();
    });
}
std::vector<uint8_t> saved(int64_t tensor) {
    auto values = tensors.get(tensor)->contiguous();
    auto first = static_cast<const uint8_t *>(values.data_ptr());
    return {first, first + values.nbytes()};
}
std::optional<std::string> name_of(int64_t) { return std::nullopt; }
void close(int64_t handle) { tensors.remove(handle); models.remove(handle); }

}
